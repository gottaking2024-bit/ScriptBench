package dev.scriptbench.runtime;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class QuickEngine {
    static { System.loadLibrary("scriptbench"); }
    private native long create(Host host, long memory);
    private native byte[] eval(long handle, byte[] code, String filename, boolean module);
    private native void close(long handle);

    public static final class Host {
        private final Path project;
        private long closeAt;
        Host(Path project) { this.project = project; }
        public boolean isStopped() { return closeAt != 0 && System.nanoTime() >= closeAt; }
        public byte[] invokeNative(byte[] op, byte[] values) {
            String name = new String(op, StandardCharsets.UTF_8);
            String input = new String(values, StandardCharsets.UTF_8);
            if (name.equals("module.es")) {
                if (input.equals("math.js")) return bytes("0export const multiply = (a,b) => a*b;");
                return bytes("1");
            }
            if (name.equals("module.legacy")) {
                try {
                    String module = input.substring(2, input.length() - 2);
                    if (!module.matches("standalone|babel|estree")) return bytes("{\"error\":\"Unknown module\"}");
                    String source = Files.readString(project.resolve("app/src/main/assets/format/" + module + ".js"));
                    return bytes("{\"value\":[\"" + module + ".js\"," + quote(source) + "]}");
                } catch (Exception e) {
                    return bytes("{\"error\":" + quote(e.toString()) + "}");
                }
            }
            if (name.equals("console")) return bytes("{\"value\":null}");
            return bytes("{\"error\":\"Unsupported host call\"}");
        }
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static String quote(String source) {
        StringBuilder text = new StringBuilder("\"");
        for (char c : source.toCharArray()) {
            switch (c) {
                case '\\' -> text.append("\\\\");
                case '"' -> text.append("\\\"");
                case '\n' -> text.append("\\n");
                case '\r' -> text.append("\\r");
                case '\t' -> text.append("\\t");
                default -> {
                    if (c < 32) text.append(String.format("\\u%04x", (int)c));
                    else text.append(c);
                }
            }
        }
        return text.append('"').toString();
    }

    private String evaluate(long handle, String code, String file, boolean module) {
        return new String(eval(handle, bytes(code), file, module), StandardCharsets.UTF_8);
    }

    private void expect(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    private void assets(long handle, Path root) throws Exception {
        for (String file : new String[] { "bootstrap.js", "values.js", "widgets.js", "host-api.js" }) {
            String code = Files.readString(root.resolve("runtime/src/main/assets/scriptable").resolve(file));
            String result = evaluate(handle, code, file, false);
            expect(result.startsWith("0"), result);
        }
        String configure = evaluate(handle,
            "__bench.configure({name:'test', inApp:true, arguments:{}})", "bridge", false);
        expect(configure.startsWith("0"), configure);
    }

    private void run(Path root) throws Exception {
        Host host = new Host(root);
        long handle = create(host, 48 * 1024 * 1024L);
        expect(handle != 0, "Could not allocate QuickJS VM");
        try {
            assets(handle, root);
            String run = evaluate(handle,
                "import {multiply} from './math.js'; globalThis.answer = await Promise.resolve(multiply(6,7));",
                "script.js", true);
            expect(run.equals("0module"), run);
            String result = evaluate(handle, "String(answer) + ' Привет 😀'", "script.js", false);
            expect(result.equals("042 Привет 😀"), result);
            String error = evaluate(handle, "\n\nthrow new Error('test failure');", "script.js", false);
            expect(error.startsWith("1Error: test failure") && error.contains("script.js:3"), error);
        } finally { close(handle); }

        handle = create(host, 64 * 1024 * 1024L);
        try {
            assets(handle, root);
            String start = evaluate(handle, """
                __bench.watch((async () => {
                  const engine = importModule("standalone");
                  return await engine.format("const x={answer:42}", {
                    parser:"babel", plugins:[importModule("babel"), importModule("estree")]
                  });
                })())
                """, "script.js", false);
            expect(start.startsWith("0"), start);
            String formatted = evaluate(handle, "__bench.pump([])", "script.js", false);
            expect(formatted.contains("const x = { answer: 42 };"), formatted);
            host.closeAt = System.nanoTime() + 80_000_000L;
            String interrupted = evaluate(handle, "while (true) {}", "script.js", false);
            expect(interrupted.contains("interrupted"), interrupted);
        } finally { close(handle); }

        host.closeAt = 0;
        handle = create(host, 8 * 1024 * 1024L);
        try {
            String memory = evaluate(handle, "new ArrayBuffer(16 * 1024 * 1024)", "script.js", false);
            expect(memory.startsWith("1") && memory.toLowerCase().contains("memory"), memory);
            String isolated = evaluate(handle, "typeof answer", "script.js", false);
            expect(isolated.equals("0undefined"), isolated);
        } finally { close(handle); }
        System.out.println("QuickJS JNI: ES modules, top-level await, Unicode, stack traces, Prettier, interrupt, heap limit and isolation passed.");
    }

    public static void main(String[] args) throws Exception { new QuickEngine().run(Path.of(args[0])); }
}
