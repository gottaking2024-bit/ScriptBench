"use strict";

const __api = (() => {
  const native = globalThis.__native;
  delete globalThis.__native;
  const parse = JSON.parse.bind(JSON);
  const encode = JSON.stringify.bind(JSON);
  const asyncCalls = new Map();
  const timers = new Map();
  const clock = Date.now.bind(Date);
  let options = {};
  let sequence = 0;
  let settled = false;
  let completed = false;
  let returned, widget, preview, output, failure;

  function call(method, ...values) {
    const response = parse(native(method, encode(values)));
    if (response.error) throw new Error(response.error);
    return response.value;
  }

  function asyncCall(method, ...values) {
    return new Promise((resolve, reject) => {
      const id = ++sequence;
      call("async", id, method, values);
      asyncCalls.set(id, { resolve, reject });
    });
  }

  function describe(value) {
    if (value instanceof Error) return String(value) + "\n" + (value.stack || "");
    if (typeof value === "string") return value;
    try { return encode(value) ?? String(value); } catch { return String(value); }
  }

  function report(level, values) {
    call("console", level, values.map(describe).join(" ").slice(0, 4000));
  }

  function schedule(milliseconds, repeats, callback, ...args) {
    if (typeof callback !== "function") throw new TypeError("Expected a timer callback");
    if (timers.size >= 128) throw new RangeError("Timer limit exceeded");
    const id = ++sequence;
    const interval = Math.max(0, Number(milliseconds) || 0);
    timers.set(id, { time: clock() + interval, interval, repeats, callback, args });
    return id;
  }

  function watch(promise) {
    Promise.resolve(promise).then(
      value => { returned = value; settled = true; },
      error => { failure = describe(error); settled = true; }
    );
  }

  function pump(replies) {
    for (const [id, success, value] of replies) {
      const task = asyncCalls.get(id);
      if (!task) continue;
      asyncCalls.delete(id);
      if (success) task.resolve(value);
      else task.reject(new Error(value));
    }
    const now = clock();
    let fired = false;
    if (!completed) {
      for (const [id, timer] of [...timers]) {
        if (timer.time > now || !timers.has(id)) continue;
        fired = true;
        if (timer.repeats) timer.time = now + Math.max(12, timer.interval);
        else timers.delete(id);
        try {
          const result = timer.callback(...timer.args);
          if (result && typeof result.then === "function") {
            result.catch(error => { failure = describe(error); settled = true; });
          }
        } catch (error) {
          failure = describe(error);
          settled = true;
        }
      }
    }
    if (failure != null) return encode({ error: failure });
    if (settled && !fired && (completed || (timers.size === 0 && asyncCalls.size === 0))) {
      return encode({ widget, preview, output, returned: typeof returned === "bigint" ? String(returned) : returned });
    }
    return "";
  }

  class Timer {
    timeInterval = 0;
    repeats = false;
    #id;
    schedule(callback) {
      this.invalidate();
      this.#id = schedule(this.timeInterval, this.repeats, callback);
    }
    invalidate() { timers.delete(this.#id); this.#id = undefined; }
    static schedule(milliseconds, repeats, callback) {
      const timer = new Timer();
      timer.timeInterval = milliseconds;
      timer.repeats = repeats;
      timer.schedule(callback);
      return timer;
    }
  }

  const moduleCache = new Map();
  const rootModule = { exports: {}, filename: "script.js" };
  function localImport(from) {
    return name => {
      if (typeof name !== "string") throw new TypeError("Expected a module name");
      const parent = from.includes("/") ? from.substring(0, from.lastIndexOf("/") + 1) : "";
      const local = name.startsWith("/") ? name : parent + name.replace(/^\.\//, "");
      let pair;
      try { pair = call("module.legacy", local); }
      catch (error) { if (local === name) throw error; pair = call("module.legacy", name); }
      const [path, body] = pair;
      if (moduleCache.has(path)) return moduleCache.get(path).exports;
      const module = { exports: {}, filename: path };
      moduleCache.set(path, module);
      try {
        new Function("module", "exports", "importModule", body)(module, module.exports, localImport(path));
      } catch (error) {
        moduleCache.delete(path);
        throw error;
      }
      return module.exports;
    };
  }

  const Script = {
    name: () => options.name,
    setWidget(value) {
      if (!(value instanceof ListWidget)) throw new TypeError("Expected a ListWidget");
      widget = value;
    },
    setShortcutOutput(value) { output = value; },
    complete() { completed = true; timers.clear(); }
  };

  function configure(value) {
    options = value;
    rootModule.filename = value.filename || "script.js";
    Object.assign(globalThis, {
      importModule: localImport(rootModule.filename),
      config: {
        runsInApp: value.inApp, runsInWidget: value.inWidget, widgetFamily: value.family,
        runsWithSiri: false, runsInActionExtension: false, runsFromHomeScreen: false,
        runsInAccessoryWidget: false, runsInNotification: false
      },
      args: Object.assign({
        queryParameters: {}, urls: [], fileURLs: [], images: [], plainTexts: [], all: [], length: 0,
        shortcutParameter: null, widgetParameter: null, notification: null, siriShortcutArguments: null, widgetAction: null
      }, value.arguments)
    });
  }

  const console = {};
  for (const level of ["log", "info", "warn", "error", "debug"]) console[level] = (...values) => report(level, values);
  Object.assign(globalThis, {
    Script, console, Timer, module: rootModule, importModule: localImport("script.js"),
    log: console.log, logWarning: console.warn, logError: console.error,
    setTimeout: (callback, ms, ...args) => schedule(ms, false, callback, ...args),
    setInterval: (callback, ms, ...args) => schedule(ms, true, callback, ...args),
    clearTimeout: id => timers.delete(id), clearInterval: id => timers.delete(id)
  });
  Object.defineProperty(globalThis, "__bench", { value: Object.freeze({ configure, pump, watch }) });
  return Object.freeze({
    call, asyncCall, options: () => options,
    preview: (value, family) => {
      if (!options.inApp) throw new Error("Widget previews require the foreground editor");
      widget = value;
      preview = family;
    },
    unavailable: name => { throw new Error(name + " is not available in ScriptBench for Android"); }
  });
})();
