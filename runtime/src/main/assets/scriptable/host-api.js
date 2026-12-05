"use strict";

class Request {
  constructor(url) {
    this.url = String(url);
    this.method = "GET"; this.headers = {}; this.body = null;
    this.timeoutInterval = 30; this.response = null; this.allowInsecureRequest = false;
  }
  async #send() {
    if (this.allowInsecureRequest) throw new Error("Request requires HTTPS with certificate validation");
    if (this.onRedirect) __api.unavailable("Request.onRedirect");
    if (this.#multipart) __api.unavailable("Request multipart uploads");
    const payload = {
      url: this.url, method: this.method, headers: this.headers,
      body: this.body instanceof Data ? { base64: this.body.toBase64String() } : this.body,
      timeout: this.timeoutInterval
    };
    const result = await __api.asyncCall("http", payload);
    this.response = result.response;
    return result;
  }
  async load() { return new Data((await this.#send()).body); }
  async loadString() {
    const { body, response } = await this.#send();
    const encoding = response.textEncodingName || "utf-8";
    const text = new Data(body).toRawString(encoding);
    if (text == null) throw new Error("Cannot decode the response as " + encoding);
    return text;
  }
  async loadJSON() { return JSON.parse((await this.loadString()).replace(/^\uFEFF/, "")); }
  async loadImage() {
    const image = Image.fromData(await this.load());
    if (!image) throw new Error("The response is not a supported image");
    return image;
  }
  #multipart = false;
  addParameterToMultipart() { this.#multipart = true; __api.unavailable("Request.addParameterToMultipart"); }
  addImageToMultipart() { this.#multipart = true; __api.unavailable("Request.addImageToMultipart"); }
  addFileToMultipart() { this.#multipart = true; __api.unavailable("Request.addFileToMultipart"); }
  addFileDataToMultipart() { this.#multipart = true; __api.unavailable("Request.addFileDataToMultipart"); }
}

class FileManager {
  static local() { return new FileManager(); }
  static iCloud() { return __api.unavailable("FileManager.iCloud"); }
  documentsDirectory() { return "/documents"; }
  libraryDirectory() { return "/library"; }
  cacheDirectory() { return "/cache"; }
  temporaryDirectory() { return "/tmp"; }
  joinPath(left, right) { return String(left).replace(/\/$/, "") + "/" + String(right).replace(/^\//, ""); }
  fileName(path, includeExtension = false) {
    const name = String(path).replace(/\/$/, "").split("/").pop();
    return includeExtension ? name : name.replace(/\.[^.]+$/, "");
  }
  fileExtension(path) { return this.fileName(path, true).match(/\.([^.]+)$/)?.[1] ?? ""; }
  fileExists(path) { return __api.call("files.exists", path); }
  isDirectory(path) { return __api.call("files.directory", path); }
  listContents(path) { return __api.call("files.list", path); }
  createDirectory(path, intermediateDirectories = false) { __api.call("files.mkdir", path, intermediateDirectories); }
  remove(path) { __api.call("files.remove", path); }
  move(source, destination) { __api.call("files.move", source, destination); }
  copy(source, destination) { __api.call("files.copy", source, destination); }
  fileSize(path) { return __api.call("files.size", path); }
  modificationDate(path) {
    const millis = __api.call("files.modified", path);
    return millis == null ? null : new Date(millis);
  }
  creationDate(path) {
    const millis = __api.call("files.created", path);
    return millis == null ? null : new Date(millis);
  }
  read(path) {
    const result = __api.call("files.read", path);
    return result == null ? null : new Data(result);
  }
  readString(path) { return this.read(path)?.toRawString() ?? null; }
  readImage(path) { const data = this.read(path); return data ? Image.fromData(data) : null; }
  write(path, data) {
    if (!(data instanceof Data)) throw new TypeError("Expected Data");
    __api.call("files.write", path, data.toBase64String());
  }
  writeString(path, text) { this.write(path, Data.fromString(text)); }
  writeImage(path, image) {
    if (!(image instanceof Image)) throw new TypeError("Expected Image");
    const base64 = __api.call("image.encode", image);
    this.write(path, new Data(base64));
  }
}

class Keychain {
  static contains(key) { return __api.call("secrets.contains", key); }
  static get(key) { return __api.call("secrets.get", key); }
  static set(key, value) { __api.call("secrets.set", key, String(value)); }
  static remove(key) { __api.call("secrets.remove", key); }
}

class Device {
  static name() { return __api.call("device", "name"); }
  static model() { return __api.call("device", "model"); }
  static systemName() { return "Android"; }
  static systemVersion() { return __api.call("device", "version"); }
  static preferredLanguages() { return __api.call("device", "languages"); }
  static locale() { return Device.preferredLanguages()[0]; }
  static language() { return Device.locale().split("-")[0]; }
  static isPad() { return __api.call("device", "tablet"); }
  static isPhone() { return !Device.isPad(); }
  static isInPortrait() { return __api.call("device", "portrait"); }
  static isInLandscape() { return !Device.isInPortrait(); }
  static isUsingDarkAppearance() { return __api.options().dark; }
  static isCharging() { return __api.call("device", "charging"); }
  static isFullyCharged() { return __api.call("device", "charged"); }
  static isDischarging() { return __api.call("device", "discharging"); }
  static batteryLevel() { return __api.call("device", "battery"); }
  static screenScale() { return __api.call("device", "scale"); }
  static screenResolution() {
    const [width, height] = __api.call("device", "pixels");
    return new Size(width, height);
  }
  static screenSize() {
    const bounds = Device.screenResolution(), scale = Device.screenScale();
    return new Size(bounds.width / scale, bounds.height / scale);
  }
  static screenBrightness() { return __api.call("device", "brightness"); }
  static volume() { return __api.call("device", "volume"); }
  static isLowPowerModeEnabled() { return __api.call("device", "lowPower"); }
}

class DateFormatter {
  dateFormat = ""; locale = ""; timeZone = "";
  #date = ""; #time = "";
  string(date) { return __api.call("date.format", this.#options(), new Date(date).getTime()); }
  date(text) {
    const millis = __api.call("date.parse", this.#options(), String(text));
    return millis == null ? null : new Date(millis);
  }
  #options() {
    return { pattern: this.dateFormat, date: this.#date, time: this.#time, locale: this.locale, zone: this.timeZone };
  }
  useNoDateStyle() { this.#date = ""; this.dateFormat = ""; }
  useShortDateStyle() { this.#date = "short"; this.dateFormat = ""; }
  useMediumDateStyle() { this.#date = "medium"; this.dateFormat = ""; }
  useLongDateStyle() { this.#date = "long"; this.dateFormat = ""; }
  useFullDateStyle() { this.#date = "full"; this.dateFormat = ""; }
  useNoTimeStyle() { this.#time = ""; this.dateFormat = ""; }
  useShortTimeStyle() { this.#time = "short"; this.dateFormat = ""; }
  useMediumTimeStyle() { this.#time = "medium"; this.dateFormat = ""; }
  useLongTimeStyle() { this.#time = "long"; this.dateFormat = ""; }
  useFullTimeStyle() { this.#time = "full"; this.dateFormat = ""; }
}

class RelativeDateTimeFormatter {
  locale = ""; #style = "long"; #named = false;
  useNumericDateTimeStyle() { this.#named = false; }
  useNamedDateTimeStyle() { this.#named = true; }
  useFullUnitsStyle() { this.#style = "long"; }
  useShortUnitsStyle() { this.#style = "short"; }
  useAbbreviatedUnitsStyle() { this.#style = "narrow"; }
  string(date, relativeTo) {
    const difference = (new Date(date) - new Date(relativeTo)) / 1000;
    return __api.call("date.relative", difference, this.locale, this.#style, this.#named);
  }
}

class Pasteboard {
  static copy(text) { return Pasteboard.copyString(text); }
  static paste() { return Pasteboard.pasteString(); }
  static copyImage() { __api.unavailable("Pasteboard.copyImage"); }
  static pasteImage() { __api.unavailable("Pasteboard.pasteImage"); }
  static copyString(text) { __api.call("clipboard.write", String(text)); }
  static pasteString() { return __api.call("clipboard.read"); }
}
class TextField {
  constructor(placeholder, text, secure = false) {
    this.placeholder = placeholder ?? ""; this.text = text ?? ""; this.isSecure = secure;
  }
  font = null; textColor = null; alignment = "left"; keyboard = "default";
  leftAlignText() { this.alignment = "left"; }
  centerAlignText() { this.alignment = "center"; }
  rightAlignText() { this.alignment = "right"; }
  setDecimalPadKeyboard() { this.keyboard = "decimal"; }
  setDefaultKeyboard() { this.keyboard = "default"; }
  setEmailAddressKeyboard() { this.keyboard = "email"; }
  setNumberPadKeyboard() { this.keyboard = "digits"; }
  setNumbersAndPunctuationKeyboard() { this.keyboard = "decimal"; }
  setPhonePadKeyboard() { this.keyboard = "phone"; }
  setTwitterKeyboard() { this.keyboard = "social"; }
  setURLKeyboard() { this.keyboard = "uri"; }
  setWebSearchKeyboard() { this.keyboard = "search"; }
}

class Alert {
  title = ""; message = ""; #actions = []; #fields = []; #cancel; #values;
  addAction(title) { this.#actions.push({ title: String(title), destructive: false }); }
  addDestructiveAction(title) { this.#actions.push({ title: String(title), destructive: true }); }
  addCancelAction(title) { this.#cancel = String(title); }
  addTextField(placeholder, text) { return this.#addField(placeholder, text, false); }
  addSecureTextField(placeholder, text) { return this.#addField(placeholder, text, true); }
  #addField(placeholder, text, secure) {
    const field = new TextField(placeholder, text, secure);
    this.#fields.push(field);
    return field;
  }
  textFieldValue(index) { return (this.#values ?? this.#fields.map(field => field.text))[index]; }
  async #present(sheet) {
    if (sheet && this.#fields.length) throw new Error("Action sheets cannot contain text fields");
    const result = await __api.asyncCall("ui.alert", {
      title: this.title, message: this.message, actions: this.#actions, cancel: this.#cancel, fields: this.#fields, sheet
    });
    this.#values = result.fields;
    this.#fields.forEach((field, index) => { if (index < result.fields.length) field.text = result.fields[index]; });
    return result.index;
  }
  present() { return this.presentAlert(); }
  presentAlert() { return this.#present(false); }
  presentSheet() { return this.#present(true); }
}
class Safari {
  static open(url) { __api.call("ui.open", String(url)); }
  static async openInApp(url) { await __api.asyncCall("ui.browser", String(url)); }
}
class ShareSheet {
  static async present(items) {
    if (!Array.isArray(items) || items.some(item => typeof item !== "string")) {
      __api.unavailable("ShareSheet items other than text and URLs");
    }
    await __api.asyncCall("ui.share", items);
  }
}
class URLScheme {
  static allParameters() { return args.queryParameters; }
  static parameter(name) { return args.queryParameters[name] ?? null; }
  static forRunningScript() { return URLScheme.forRunningScriptWithName(Script.name()); }
  static forRunningScriptWithName(name) {
    return "scriptbench://run?scriptName=" + encodeURIComponent(name);
  }
  static forOpeningScript() { return URLScheme.forRunningScript() + "&view=editor"; }
  static forOpeningScriptSettings() { return URLScheme.forRunningScript() + "&view=settings"; }
}
class Notification {
  #repeated = false;
  identifier = UUID.string(); title = ""; subtitle = ""; body = "";
  scriptName = Script.name(); sound = null; openURL = null; userInfo = {};
  nextTriggerDate = null; deliveryDate = null;
  get actions() { return []; }
  addAction() { __api.unavailable("Notification.addAction"); }
  setTriggerDate(date) {
    this.nextTriggerDate = new Date(date);
    if (!Number.isFinite(this.nextTriggerDate.getTime())) throw new TypeError("Invalid notification date");
    this.#repeated = false;
  }
  setDailyTrigger(hour, minute, repeats) {
    this.#repeated = !!repeats;
    const date = new Date();
    date.setHours(hour, minute, 0, 0);
    if (date.getTime() <= Date.now()) date.setDate(date.getDate() + 1);
    this.nextTriggerDate = date;
  }
  setWeeklyTrigger(weekday, hour, minute, repeats) {
    this.setDailyTrigger(hour, minute, repeats);
    const next = this.nextTriggerDate;
    next.setDate(next.getDate() + (Number(weekday) - 1 - next.getDay() + 7) % 7);
  }
  async schedule() {
    if (this.#repeated) __api.unavailable("Repeating notifications");
    if (this.badge != null || this.preferredContentHeight != null || this.threadIdentifier != null) {
      __api.unavailable("Notification badge, custom height and thread settings");
    }
    return await __api.asyncCall("notification.schedule", {
      identifier: this.identifier, title: this.title, subtitle: this.subtitle, body: this.body,
      sound: this.sound, openURL: this.openURL, userinfo: this.userInfo, nextTriggerDate: this.nextTriggerDate
    });
  }
  remove() { return __api.asyncCall("notification.remove", "any", [this.identifier]); }
  static #restore(value) {
    const record = new Notification();
    const { userinfo, ...props } = value;
    Object.assign(record, props);
    record.userInfo = userinfo;
    record.nextTriggerDate = props.nextTriggerDate ? new Date(props.nextTriggerDate) : null;
    record.deliveryDate = props.deliveryDate ? new Date(props.deliveryDate) : null;
    return record;
  }
  static async allPending() { return (await __api.asyncCall("notification.pending")).map(Notification.#restore); }
  static async allDelivered() { return (await __api.asyncCall("notification.delivered")).map(Notification.#restore); }
  static removeAllPending() { return __api.asyncCall("notification.remove", "pending"); }
  static removeAllDelivered() { return __api.asyncCall("notification.remove", "delivered"); }
  static removePending(identifiers) { return __api.asyncCall("notification.remove", "pending", identifiers); }
  static removeDelivered(identifiers) { return __api.asyncCall("notification.remove", "delivered", identifiers); }
  static current() { return args.notification; }
  static resetCurrent() { args.notification = null; }
}

class XMLParser {
  constructor(xml) { this.string = String(xml); }
  parse() {
    let events;
    try { events = __api.call("xml", this.string); }
    catch (error) { this.parseErrorOccurred?.(error); return false; }
    for (const [type, ...args] of events) this[type]?.(...args);
    return true;
  }
}

const unsupported = [
  "Calendar", "CalendarEvent", "CallbackURL", "Contact", "ContactsContainer", "ContactsGroup",
  "DatePicker", "Dictation", "DocumentPicker", "Location", "Mail", "Message",
  "Photos", "Camera", "QuickLook", "RecurrenceRule", "Reminder", "Speech", "UITable",
  "UITableCell", "UITableRow", "WebView"
];
for (const name of unsupported) {
  globalThis[name] = new Proxy(function () {}, {
    construct: () => __api.unavailable(name),
    get: (_, member) => () => __api.unavailable(name + "." + String(member))
  });
}
Object.assign(globalThis, {
  Request, FileManager, Keychain, Device, DateFormatter, RelativeDateTimeFormatter, Pasteboard,
  Alert, TextField, Safari, ShareSheet, URLScheme, Notification, XMLParser
});

for (const name of ["addTag", "allExtendedAttributes", "allFileBookmarks", "allTags", "bookmarkedPath",
  "bookmarkExists", "downloadFileFromiCloud", "getUTI", "isFileDownloaded", "isFileStoredIniCloud",
  "readExtendedAttribute", "removeExtendedAttribute", "removeTag", "writeExtendedAttribute"]) {
  FileManager.prototype[name] = () => __api.unavailable("FileManager." + name);
}
for (const name of ["isFaceDown", "isFaceUp", "isInPortraitUpsideDown", "isInLandscapeLeft",
  "isInLandscapeRight", "setScreenBrightness"]) Device[name] = () => __api.unavailable("Device." + name);
