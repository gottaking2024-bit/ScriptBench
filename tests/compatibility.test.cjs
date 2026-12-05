const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");
const crypto = require("node:crypto");

function createEnvironment(options = {}, httpReply = {answer: 42}) {
  const calls = [];
  const replies = [];
  const files = new Map();
  const secrets = new Map();
  const notifications = new Map();
  const messages = [];
  const modules = new Map(Object.entries({
    "math.js": "module.exports.multiply = (x, y) => x * y;",
    "dir/index.js": "module.exports = importModule('./part');",
    "dir/part.js": "module.exports = 24;"
  }));
  function synchronous(op, args) {
    calls.push([op, args]);
    const [value, extra] = args;
    switch (op) {
      case "uuid": return crypto.randomUUID();
      case "console": messages.push(args); return null;
      case "module.legacy": {
        const name = [value, value + ".js", value + "/index.js"].find(key => modules.has(key));
        if (!name) throw new Error("Module unavailable or not approved");
        return [name, modules.get(name)];
      }
      case "async": {
        const [id, method] = args;
        const data = args[2];
        if (method === "http") {
          if (data[0].url.includes("unreachable")) replies.push([id, false, "TLS error"]);
          else if (typeof httpReply === "function") replies.push([id, true, httpReply(data[0])]);
          else replies.push([id, true, { body: Buffer.from(JSON.stringify(httpReply)).toString("base64"),
            response: { statusCode: 200, headers: { "content-type": "application/json" } } }]);
        } else if (method === "ui.alert") {
          replies.push([id, true, { index: 0, fields: ["entered value"] }]);
        } else if (method === "notification.schedule") {
          notifications.set(data[0].identifier, data[0]);
          replies.push([id, true, data[0].identifier]);
        } else if (method === "notification.pending") {
          replies.push([id, true, [...notifications.values()]]);
        } else if (method === "notification.delivered") {
          replies.push([id, true, []]);
        } else if (method === "notification.remove") {
          data[1]?.forEach(key => notifications.delete(key));
          replies.push([id, true, null]);
        } else if (method === "ui.browser" || method === "ui.share") {
          replies.push([id, true, null]);
        } else throw new Error("Unsupported mock async operation");
        return null;
      }
      case "data.encode": return Buffer.from(value).toString("base64");
      case "data.decode": {
        try {
          return new TextDecoder(extra || "utf-8", {fatal: true, ignoreBOM: true}).decode(Buffer.from(value, "base64"));
        } catch { return null; }
      }
      case "data.validate": return /^[A-Za-z0-9+/]+={0,2}$/.test(value) ? value : null;
      case "data.fromBytes": return Buffer.from(value).toString("base64");
      case "data.bytes": return [...Buffer.from(value, "base64")];
      case "image.size": return { width: 3, height: 2 };
      case "image.encode": return "eA==";
      case "files.write": files.set(value, extra); return null;
      case "files.read": return files.get(value) ?? null;
      case "files.exists": return files.has(value);
      case "files.remove": files.delete(value); return null;
      case "secrets.set": secrets.set(value, extra); return null;
      case "secrets.get": {
        if (!secrets.has(value)) throw new Error("Secret not found");
        return secrets.get(value);
      }
      case "secrets.contains": return secrets.has(value);
      case "secrets.remove": secrets.delete(value); return null;
      case "device": return { battery: .75, scale: 2.5, pixels: [1080, 1920], languages: ["en-US"] }[value];
      case "date.format": return new Date(extra).toISOString().slice(0, 10);
      case "date.parse": return Date.parse(extra) || null;
      case "date.relative": return "tomorrow";
      case "clipboard.write": files.set("clip", value); return null;
      case "clipboard.read": return files.get("clip") ?? null;
      case "ui.open": return null;
      case "xml": {
        if (value.includes("!DOCTYPE")) throw new Error("DTD prohibited");
        return [["didStartDocument"], ["didStartElement", "item", { id: "1" }], ["foundCharacters", "Hi"],
          ["didEndElement", "item"], ["didEndDocument"]];
      }
      default: throw new Error("Unsupported mock operation: " + op);
    }
  }
  const context = vm.createContext({
    __native(op, raw) {
      try { return JSON.stringify({ value: synchronous(op, JSON.parse(raw)) }); }
      catch (error) { return JSON.stringify({ error: error.message }); }
    }
  });
  const dir = path.join(__dirname, "../runtime/src/main/assets/scriptable");
  for (const file of ["bootstrap.js", "values.js", "widgets.js", "host-api.js"]) {
    vm.runInContext(fs.readFileSync(path.join(dir, file), "utf8"), context, { filename: file });
  }
  const config = { name: "Test Script", inApp: true, inWidget: false, dark: false, arguments: {}, ...options };
  vm.runInContext("__bench.configure(" + JSON.stringify(config) + ")", context);
  return {
    calls, messages,
    evaluate(code) { return JSON.parse(vm.runInContext("JSON.stringify(" + code + ")", context)); },
    async run(source) {
      vm.runInContext("__bench.watch((async () => {" + source + "\n})())", context, { filename: "script.js" });
      for (let attempt = 0; attempt < 30; attempt++) {
        const result = vm.runInContext("__bench.pump(" + JSON.stringify(replies.splice(0)) + ")", context);
        if (result) return JSON.parse(result);
        await new Promise(resolve => setTimeout(resolve, 3));
      }
      throw new Error("Script did not resolve");
    }
  };
}

test("Color, Font, Point, Size, Rect, LinearGradient and UUID", () => {
  const env = createEnvironment({ dark: true });
  const result = env.evaluate(`(() => {
    const rect = new Rect(1, 2, 4, 6);
    rect.origin = new Point(2, 3);
    rect.size = new Size(8, 10);
    const color = Color.dynamic(Color.white(), new Color("#152aFF", 0.4));
    const gradient = new LinearGradient();
    gradient.colors = [Color.white(), color];
    return { color, rect, maximum: rect.maxY, font: Font.semiboldRoundedSystemFont(15),
      headline: Font.headline(), gradient, uuid: UUID.string() };
  })()`);
  assert.equal(result.color.hex, "152aff");
  assert.equal(result.color.alpha, .4);
  assert.deepEqual(result.rect, { x: 2, y: 3, width: 8, height: 10 });
  assert.equal(result.maximum, 13);
  assert.equal(result.font.weight, 600);
  assert.equal(result.headline.size, 17);
  assert.equal(result.gradient.endPoint.y, 1);
  assert.match(result.uuid, /^[a-f0-9-]{36}$/);
});

test("Data, Image, Path and DrawContext preserve bytes and drawing commands", () => {
  const env = createEnvironment();
  const result = env.evaluate(`(() => {
    const data = Data.fromString("Привет ⚡");
    const picture = Image.fromData(data);
    const path = new Path();
    path.move(new Point(1, 2));
    path.addQuadCurve(new Point(7, 9), new Point(3, 5));
    path.closeSubpath();
    const context = new DrawContext();
    context.size = new Size(30, 20);
    context.addPath(path);
    context.fillPath();
    context.setFontSize(9);
    context.drawTextInRect("label", new Rect(0, 0, 30, 20));
    return { raw: data.toRawString(), invalid: Data.fromBase64String("!?"), picture,
      bytes: Data.fromBytes([0, 255]).getBytes(), drawing: context.getImage(),
      jpeg: Data.fromJPEG(picture).toBase64String() };
  })()`);
  assert.equal(result.raw, "Привет ⚡");
  assert.equal(result.invalid, null);
  assert.deepEqual(result.bytes, [0, 255]);
  assert.equal(result.picture.size.width, 3);
  assert.equal(result.drawing.draw[0][1][1][0], "quad");
  assert.equal(result.drawing.draw[1][4].size, 9);
  assert.equal(result.jpeg, "eA==");
});

test("Widget tree, formatting, URLs, nested stacks and preview", async () => {
  const env = createEnvironment({ arguments: { widgetParameter: "Parameter" } });
  const result = await env.run(`
    const widget = new ListWidget();
    const stack = widget.addStack();
    stack.layoutVertically();
    stack.setPadding(1, 2, 3, 4);
    const title = stack.addText(args.widgetParameter);
    title.centerAlignText();
    title.url = "https://example.com";
    stack.addSpacer();
    const date = stack.addDate(new Date("2026-03-19T12:00:00Z"));
    date.applyTimeStyle();
    const symbol = SFSymbol.named("star.fill");
    symbol.applyBoldWeight();
    const image = stack.addImage(symbol.image);
    image.imageSize = new Size(16, 16);
    image.applyFillingContentMode();
    widget.refreshAfterDate = new Date("2026-03-19T12:10:00Z");
    Script.setWidget(widget);
    await widget.presentLarge();
    Script.complete();
  `);
  assert.equal(result.preview, "large");
  assert.equal(result.widget.children[0].axis, "vertical");
  assert.deepEqual(result.widget.children[0].padding, [1, 2, 3, 4]);
  const [title, spacer, date, img] = result.widget.children[0].children;
  assert.equal(title.text, "Parameter");
  assert.equal(title.alignment, "center");
  assert.equal(spacer.length, null);
  assert.equal(date.style, "time");
  assert.equal(img.image.font.weight, 700);
  assert.equal(img.mode, "fill");
});

test("Request preserves response metadata and propagates transport errors", async () => {
  const env = createEnvironment();
  const result = await env.run(`
    const request = new Request("https://example.com/");
    request.headers = { Accept: "application/json" };
    request.timeoutInterval = 10;
    const value = await request.loadJSON();
    Script.setShortcutOutput([value.answer, request.response.statusCode, request.response.headers["content-type"]]);
  `);
  assert.deepEqual(result.output, [42, 200, "application/json"]);
  assert.equal(env.calls.find(it => it[0] === "async")[1][2][0].timeout, 10);
  const error = await createEnvironment().run('await new Request("https://unreachable.invalid").loadString();');
  assert.match(error.error, /TLS error/);
  const insecure = await createEnvironment().run('const request = new Request("http://x"); request.allowInsecureRequest = true; await request.load();');
  assert.match(insecure.error, /requires HTTPS/);
});

test("FileManager, Keychain, Device, DateFormatter and relative dates", () => {
  const env = createEnvironment();
  const result = env.evaluate(`(() => {
    const fm = FileManager.local();
    const file = fm.joinPath(fm.documentsDirectory(), "hello.txt");
    fm.writeString(file, "hello");
    const stored = fm.readString(file);
    fm.remove(file);
    Keychain.set("token", "abc");
    const token = Keychain.get("token");
    Keychain.remove("token");
    const formatter = new DateFormatter();
    formatter.dateFormat = "yyyy-MM-dd";
    const relative = new RelativeDateTimeFormatter();
    relative.useNamedDateTimeStyle();
    return { file, stored, exists: fm.fileExists(file), token, removed: !Keychain.contains("token"),
      level: Device.batteryLevel(), size: Device.screenSize(), date: formatter.string(new Date("2026-04-04")),
      parsed: formatter.date("2026-04-04"), relative: relative.string(new Date(86400000), new Date(0)) };
  })()`);
  assert.deepEqual(result, { file: "/documents/hello.txt", stored: "hello", exists: false,
    token: "abc", removed: true, level: .75, size: { width: 432, height: 768 }, date: "2026-04-04",
    parsed: "2026-04-04T00:00:00.000Z", relative: "tomorrow" });
});

test("Alert/TextField, Pasteboard, Safari, ShareSheet, URLScheme and XML callbacks", async () => {
  const env = createEnvironment({ arguments: { queryParameters: { key: "value" } } });
  const result = await env.run(`
    const alert = new Alert();
    const field = alert.addSecureTextField("Token");
    field.setNumberPadKeyboard();
    const result = await alert.present();
    Pasteboard.copyString(alert.textFieldValue(0));
    Safari.open("https://example.com/");
    await Safari.openInApp("https://example.com/");
    await ShareSheet.present(["Text"]);
    const parser = new XMLParser("<item id='1'>Hi</item>");
    let item;
    parser.didStartElement = (name, attrs) => { item = name + attrs.id; };
    parser.foundCharacters = value => { item += value; };
    const parsed = parser.parse();
    const bad = new XMLParser("<!DOCTYPE x><x />");
    let failed = false;
    bad.parseErrorOccurred = () => { failed = true; };
    const invalid = bad.parse();
    return [result, field.text, Pasteboard.pasteString(), URLScheme.parameter("key"),
      URLScheme.forOpeningScript(), item, parsed, invalid, failed];
  `);
  assert.deepEqual(result.returned, [0, "entered value", "entered value", "value",
    "scriptbench://run?scriptName=Test%20Script&view=editor", "item1Hi", true, false, true]);
  assert.equal(env.calls.find(it => it[0] === "async")[1][2][0].fields[0].keyboard, "digits");
});

test("Timer, top-level await, module APIs, console and widget context", async () => {
  const env = createEnvironment({ inApp: false, inWidget: true, family: "medium", arguments: { widgetParameter: "W" } });
  const result = await env.run(`
    const n = importModule("math").multiply(3, 4);
    const extra = importModule("dir");
    new Timer().invalidate();
    await new Promise(resolve => Timer.schedule(2, false, resolve));
    let count = 0;
    await new Promise(resolve => {
      const t = Timer.schedule(1, true, () => { if (++count === 2) { t.invalidate(); resolve(); } });
    });
    module.exports = { n };
    console.log("ready", n);
    console.warn("warning");
    console.error("error");
    return [n + extra, config.runsInWidget, config.widgetFamily, args.widgetParameter, Script.name(), count];
  `);
  assert.deepEqual(result.returned, [36, true, "medium", "W", "Test Script", 2]);
  assert.deepEqual(env.messages.map(value => value[0]), ["log", "warn", "error"]);
  const failure = await createEnvironment().run('new Calendar();');
  assert.match(failure.error, /Calendar is not available/);
  const unavailable = await createEnvironment().run('importModule("unapproved");');
  assert.match(unavailable.error, /not approved/);
});

test("Notification schedules one-time work and supports listing and removal", async () => {
  const env = createEnvironment();
  const result = await env.run(`
    const notification = new Notification();
    notification.identifier = "test";
    notification.title = "Work reminder";
    notification.body = "Review the script";
    notification.userInfo = { item: 1 };
    notification.setTriggerDate(new Date("2027-12-01T10:00:00Z"));
    const id = await notification.schedule();
    const [pending] = await Notification.allPending();
    await notification.remove();
    return [id, pending instanceof Notification, pending.title, pending.nextTriggerDate.toISOString(),
      (await Notification.allPending()).length, Notification.current()];
  `);
  assert.deepEqual(result.returned, ["test", true, "Work reminder", "2027-12-01T10:00:00.000Z", 0, null]);
  const unsupported = await createEnvironment().run(
    "const notice = new Notification(); notice.setDailyTrigger(13, 30, true); await notice.schedule();"
  );
  assert.match(unsupported.error, /Repeating notifications is not available/);
});

test("Offline API index covers all class rows and all links are unique", () => {
  const index = JSON.parse(fs.readFileSync(path.join(__dirname, "../app/src/main/assets/api-reference.json"), "utf8"));
  assert.equal(index.length, 60);
  assert.equal(new Set(index.map(item => item.name)).size, 60);
  assert.equal(index.flatMap(item => item.members).length, 743);
  assert.ok(index.every(item => new Set(item.members.map(member => member.anchor)).size === item.members.length));
  assert.ok(index.find(item => item.name === "ListWidget").members.some(member => member.name === "presentSmall()"));
});

test("Finance gallery uses currency defaults for an empty widget parameter", async () => {
  const script = fs.readFileSync(path.join(__dirname, "../app/src/main/assets/gallery/finance.js"), "utf8");
  for (const widgetParameter of [undefined, null, "", "   ", "eur,usd"]) {
    const env = createEnvironment({
      family: "small", inWidget: true, inApp: false,
      arguments: { widgetParameter }
    }, {date: "2026-12-04", rates: {USD: 1.0801}});
    const result = await env.run(script);
    assert.equal(result.error, undefined);
    assert.equal(result.widget.children[0].text, "EUR → USD");
    assert.equal(result.widget.children[1].text, "1.0801");
  }
  const custom = createEnvironment({
    family: "small", inWidget: true, inApp: false,
    arguments: {widgetParameter: "", shortcutParameter: "usd,jpy"}
  }, {date: "2026-12-04", rates: {JPY: 150.25}});
  assert.equal((await custom.run(script)).widget.children[0].text, "USD → JPY");
  const invalid = createEnvironment({arguments: {widgetParameter: "USD,USD"}});
  assert.match((await invalid.run(script)).error, /different ISO currency codes/);
  assert.equal(invalid.calls.some(([operation]) => operation === "async"), false);
});

test("Request decodes a declared charset and reads JSON with a UTF-8 BOM", async () => {
  const env = createEnvironment({}, ({url}) => {
    const cyrillic = url.endsWith("/text");
    return {
      body: (cyrillic ? Buffer.from([0xcf, 0xf0, 0xe8, 0xe2, 0xe5, 0xf2])
        : Buffer.from('\uFEFF{"answer":42}')).toString("base64"),
      response: {statusCode: 200, textEncodingName: cyrillic ? "windows-1251" : "UTF-8"}
    };
  });
  const result = await env.run(`
    const text = await new Request("https://example.test/text").loadString();
    const json = await new Request("https://example.test/json").loadJSON();
    return [text, json.answer];
  `);
  assert.deepEqual(result.returned, ["Привет", 42]);
});
