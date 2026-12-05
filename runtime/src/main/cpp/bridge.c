#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "quickjs/quickjs.h"

typedef struct {
    JNIEnv *env;
    jobject host;
    jmethodID call, stopped;
    JSRuntime *runtime;
    JSContext *context;
} Engine;

static jbyteArray bytes(JNIEnv *env, const char *text, size_t size) {
    jbyteArray result = (*env)->NewByteArray(env, (jsize)size);
    if (result && size) (*env)->SetByteArrayRegion(env, result, 0, (jsize)size, (const jbyte *)text);
    return result;
}

static jbyteArray result(JNIEnv *env, int failed, const char *message, size_t size) {
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size + 1);
    jbyte prefix = failed ? '1' : '0';
    if (!out) return NULL;
    (*env)->SetByteArrayRegion(env, out, 0, 1, &prefix);
    if (size) (*env)->SetByteArrayRegion(env, out, 1, (jsize)size, (const jbyte *)message);
    return out;
}

static int interrupted(JSRuntime *runtime, void *opaque) {
    Engine *engine = opaque;
    JNIEnv *env = engine->env;
    return (*env)->CallBooleanMethod(env, engine->host, engine->stopped);
}

static jbyteArray native_call(Engine *engine, const char *operation, size_t op_size,
                              const char *payload, size_t payload_size) {
    JNIEnv *env = engine->env;
    if (payload_size > 8000000 || op_size > 80) return NULL;
    jbyteArray op = bytes(env, operation, op_size), input = bytes(env, payload, payload_size);
    jbyteArray response = (*env)->CallObjectMethod(env, engine->host, engine->call, op, input);
    (*env)->DeleteLocalRef(env, op);
    (*env)->DeleteLocalRef(env, input);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return NULL;
    }
    return response;
}

static JSValue host_call(JSContext *ctx, JSValueConst receiver, int argc, JSValueConst *argv) {
    if (argc != 2 || !JS_IsString(argv[0]) || !JS_IsString(argv[1]))
        return JS_ThrowTypeError(ctx, "Invalid native request");
    Engine *engine = JS_GetContextOpaque(ctx);
    JNIEnv *env = engine->env;
    size_t op_size, payload_size;
    const char *op = JS_ToCStringLen(ctx, &op_size, argv[0]);
    const char *payload = JS_ToCStringLen(ctx, &payload_size, argv[1]);
    jbyteArray response = op && payload ? native_call(engine, op, op_size, payload, payload_size) : NULL;
    if (op) JS_FreeCString(ctx, op);
    if (payload) JS_FreeCString(ctx, payload);
    if (!response) return JS_ThrowInternalError(ctx, "Native request failed or exceeded its limit");
    jbyte *data = (*env)->GetByteArrayElements(env, response, NULL);
    JSValue value = data
        ? JS_NewStringLen(ctx, (const char *)data, (*env)->GetArrayLength(env, response))
        : JS_ThrowOutOfMemory(ctx);
    if (data) (*env)->ReleaseByteArrayElements(env, response, data, JNI_ABORT);
    (*env)->DeleteLocalRef(env, response);
    return value;
}

static JSModuleDef *load_module(JSContext *ctx, const char *name, void *opaque) {
    Engine *engine = opaque;
    JNIEnv *env = engine->env;
    jbyteArray response = native_call(engine, "module.es", 9, name, strlen(name));
    if (!response) {
        JS_ThrowReferenceError(ctx, "Cannot load module %s", name);
        return NULL;
    }
    jbyte *data = (*env)->GetByteArrayElements(env, response, NULL);
    int size = (*env)->GetArrayLength(env, response);
    JSValue compiled = JS_UNDEFINED;
    if (data && size && data[0] == '0') {
        char *source = calloc((size_t)size, 1);
        if (source) {
            memcpy(source, data + 1, (size_t)size - 1);
            compiled = JS_Eval(ctx, source, (size_t)size - 1, name,
                               JS_EVAL_TYPE_MODULE | JS_EVAL_FLAG_COMPILE_ONLY);
            free(source);
        } else compiled = JS_ThrowOutOfMemory(ctx);
    } else {
        compiled = JS_ThrowReferenceError(ctx, "Module unavailable or not approved: %s", name);
    }
    if (data) (*env)->ReleaseByteArrayElements(env, response, data, JNI_ABORT);
    (*env)->DeleteLocalRef(env, response);
    if (JS_IsException(compiled)) return NULL;
    JSModuleDef *module = JS_VALUE_GET_PTR(compiled);
    JS_FreeValue(ctx, compiled);
    return module;
}

JNIEXPORT jlong JNICALL Java_dev_scriptbench_runtime_QuickEngine_create(
    JNIEnv *env, jobject self, jobject host, jlong memory) {
    Engine *engine = calloc(1, sizeof(*engine));
    if (!engine) return 0;
    engine->env = env;
    engine->runtime = JS_NewRuntime();
    if (!engine->runtime) { free(engine); return 0; }
    JS_SetMemoryLimit(engine->runtime, (size_t)memory);
    JS_SetMaxStackSize(engine->runtime, 512 * 1024);
    engine->context = JS_NewContext(engine->runtime);
    if (!engine->context) { JS_FreeRuntime(engine->runtime); free(engine); return 0; }
    engine->host = (*env)->NewGlobalRef(env, host);
    jclass cls = (*env)->GetObjectClass(env, host);
    engine->call = (*env)->GetMethodID(env, cls, "invokeNative", "([B[B)[B");
    engine->stopped = (*env)->GetMethodID(env, cls, "isStopped", "()Z");
    (*env)->DeleteLocalRef(env, cls);
    JS_SetContextOpaque(engine->context, engine);
    JS_SetInterruptHandler(engine->runtime, interrupted, engine);
    JS_SetModuleLoaderFunc(engine->runtime, NULL, load_module, engine);
    JSValue global = JS_GetGlobalObject(engine->context);
    JS_SetPropertyStr(engine->context, global, "__native", JS_NewCFunction(engine->context, host_call, "__native", 2));
    JS_FreeValue(engine->context, global);
    return (jlong)(intptr_t)engine;
}

static jbyteArray error_result(JNIEnv *env, JSContext *ctx) {
    JSValue error = JS_GetException(ctx);
    const char *owned_message = JS_ToCString(ctx, error);
    const char *message = owned_message;
    JSValue stack = JS_GetPropertyStr(ctx, error, "stack");
    const char *trace = JS_IsString(stack) ? JS_ToCString(ctx, stack) : NULL;
    jbyteArray out;
    if (trace && message) {
        size_t size = strlen(message) + strlen(trace) + 1;
        char *combined = malloc(size + 1);
        if (combined) {
            snprintf(combined, size + 1, "%s\n%s", message, trace);
            out = result(env, 1, combined, size);
            free(combined);
        } else out = result(env, 1, message, strlen(message));
    } else {
        if (!message) message = "JavaScript evaluation failed";
        out = result(env, 1, message, strlen(message));
    }
    if (trace) JS_FreeCString(ctx, trace);
    if (owned_message) JS_FreeCString(ctx, owned_message);
    JS_FreeValue(ctx, stack);
    JS_FreeValue(ctx, error);
    return out;
}

JNIEXPORT jbyteArray JNICALL Java_dev_scriptbench_runtime_QuickEngine_eval(
    JNIEnv *env, jobject self, jlong handle, jbyteArray source, jstring filename, jboolean detect) {
    Engine *engine = (Engine *)(intptr_t)handle;
    engine->env = env;
    JS_UpdateStackTop(engine->runtime);
    JSContext *ctx = engine->context;
    int size = (*env)->GetArrayLength(env, source);
    char *code = calloc((size_t)size + 1, 1);
    if (!code) return result(env, 1, "Allocation failed", 17);
    (*env)->GetByteArrayRegion(env, source, 0, size, (jbyte *)code);
    const char *name = (*env)->GetStringUTFChars(env, filename, NULL);
    int is_module = detect;
    JSValue value = JS_Eval(ctx, code, (size_t)size, name, is_module ? JS_EVAL_TYPE_MODULE : JS_EVAL_TYPE_GLOBAL);
    (*env)->ReleaseStringUTFChars(env, filename, name);
    free(code);
    if (JS_IsException(value)) return error_result(env, ctx);
    if (is_module) {
        JSValue global = JS_GetGlobalObject(ctx);
        JS_SetPropertyStr(ctx, global, "__modulePromise", JS_DupValue(ctx, value));
        JS_FreeValue(ctx, global);
    }
    JSContext *job_ctx;
    while (JS_IsJobPending(engine->runtime)) {
        if (interrupted(engine->runtime, engine)) {
            JS_FreeValue(ctx, value);
            return result(env, 1, "Execution interrupted", 21);
        }
        if (JS_ExecutePendingJob(engine->runtime, &job_ctx) < 0) {
            JS_FreeValue(ctx, value);
            return error_result(env, job_ctx);
        }
    }
    if (JS_IsString(value)) {
        size_t length;
        const char *string = JS_ToCStringLen(ctx, &length, value);
        jbyteArray out = string && length <= 8000000
            ? result(env, 0, string, length) : result(env, 1, "Result exceeds transport limit", 30);
        if (string) JS_FreeCString(ctx, string);
        JS_FreeValue(ctx, value);
        return out;
    }
    JS_FreeValue(ctx, value);
    return result(env, 0, is_module ? "module" : "", is_module ? 6 : 0);
}

JNIEXPORT void JNICALL Java_dev_scriptbench_runtime_QuickEngine_close(
    JNIEnv *env, jobject self, jlong handle) {
    Engine *engine = (Engine *)(intptr_t)handle;
    JS_FreeContext(engine->context);
    JS_FreeRuntime(engine->runtime);
    (*env)->DeleteGlobalRef(env, engine->host);
    free(engine);
}
