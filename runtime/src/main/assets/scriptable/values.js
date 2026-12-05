"use strict";

class Color {
  constructor(hex, alpha) {
    const value = String(hex).replace(/^#/, "");
    const full = value.length === 3 ? value.replace(/./g, c => c + c) : value;
    if (!/^[\da-f]{6}([\da-f]{2})?$/i.test(full)) throw new TypeError("Expected a hex color");
    this.hex = full.slice(0, 6).toLowerCase();
    this.red = parseInt(full.slice(0, 2), 16) / 255;
    this.green = parseInt(full.slice(2, 4), 16) / 255;
    this.blue = parseInt(full.slice(4, 6), 16) / 255;
    this.alpha = alpha === undefined ? (full.length === 8 ? parseInt(full.slice(6), 16) / 255 : 1)
      : Math.max(0, Math.min(1, Number(alpha)));
  }
  static dynamic(light, dark) { return __api.options().dark ? dark : light; }
}
const palette = {
  black: "000000", white: "ffffff", gray: "808080", lightGray: "aaaaaa", darkGray: "555555",
  red: "ff0000", green: "00ff00", blue: "0000ff", cyan: "00ffff", yellow: "ffff00",
  magenta: "ff00ff", orange: "ff8000", purple: "800080", brown: "996633"
};
for (const [name, hex] of Object.entries(palette)) Color[name] = () => new Color(hex);
Color.clear = () => new Color("000", 0);

class Point { constructor(x, y) { this.x = x; this.y = y; } }
class Size { constructor(width, height) { this.width = width; this.height = height; } }
class Rect {
  constructor(x, y, width, height) {
    this.x = x; this.y = y; this.width = width; this.height = height;
  }
  get minX() { return this.x; }
  get minY() { return this.y; }
  get maxX() { return this.x + this.width; }
  get maxY() { return this.y + this.height; }
  get midX() { return this.x + this.width / 2; }
  get midY() { return this.y + this.height / 2; }
  get origin() { return new Point(this.x, this.y); }
  set origin(point) { this.x = point.x; this.y = point.y; }
  get size() { return new Size(this.width, this.height); }
  set size(size) { this.width = size.width; this.height = size.height; }
}

class Font {
  constructor(name, size) { this.name = String(name); this.size = Number(size); this.weight = 400; }
  static systemFont(size) { return new Font("sans-serif", size); }
}
const weights = {
  ultraLight: 100, thin: 200, light: 300, regular: 400, medium: 500,
  semibold: 600, bold: 700, heavy: 800, black: 900
};
for (const [name, weight] of Object.entries(weights)) {
  Font[name + "SystemFont"] = size => Object.assign(Font.systemFont(size), { weight });
  Font[name + "MonospacedSystemFont"] = size => Object.assign(new Font("monospace", size), { weight });
  Font[name + "RoundedSystemFont"] = size => Object.assign(new Font("sans-serif", size), { weight });
  Font[name + "SerifSystemFont"] = size => Object.assign(new Font("serif", size), { weight });
}
Font.italicSystemFont = size => Object.assign(Font.systemFont(size), { italic: true });
const textStyles = {
  largeTitle: [34, 400], title1: [28, 400], title2: [22, 400], title3: [20, 400], headline: [17, 600],
  body: [17, 400], callout: [16, 400], subheadline: [15, 400], footnote: [13, 400],
  caption1: [12, 400], caption2: [11, 400]
};
for (const [name, [size, weight]] of Object.entries(textStyles)) {
  Font[name] = () => Object.assign(Font.systemFont(size), { weight });
}

class LinearGradient {
  colors = []; locations = [];
  startPoint = new Point(0.5, 0); endPoint = new Point(0.5, 1);
}

class Data {
  #base64;
  constructor(base64) { this.#base64 = base64; }
  static fromString(string) { return new Data(__api.call("data.encode", String(string))); }
  static fromBase64String(string) {
    const result = __api.call("data.validate", String(string));
    return result == null ? null : new Data(result);
  }
  static fromBytes(bytes) { return new Data(__api.call("data.fromBytes", [...bytes])); }
  static fromFile(path) { return FileManager.local().read(path); }
  static fromPNG(image) {
    if (!(image instanceof Image)) throw new TypeError("Expected Image");
    return new Data(__api.call("image.encode", image, "png"));
  }
  static fromJPEG(image) {
    if (!(image instanceof Image)) throw new TypeError("Expected Image");
    return new Data(__api.call("image.encode", image, "jpeg"));
  }
  toRawString(encoding = "utf-8") { return __api.call("data.decode", this.#base64, encoding); }
  toBase64String() { return this.#base64; }
  getBytes() { return __api.call("data.bytes", this.#base64); }
}

class Image {
  constructor(spec) { Object.assign(this, spec); }
  static fromData(data) {
    if (!(data instanceof Data)) throw new TypeError("Expected Data");
    const base64 = data.toBase64String();
    const size = __api.call("image.size", base64);
    return size == null ? null : new Image({ base64, size });
  }
  static fromFile(path) { return FileManager.local().readImage(path); }
}

class Path {
  commands = [];
  move(point) { this.commands.push(["move", point]); }
  addLine(point) { this.commands.push(["line", point]); }
  addLines(points) { if (points.length) { this.move(points[0]); points.slice(1).forEach(p => this.addLine(p)); } }
  addQuadCurve(point, control) { this.commands.push(["quad", point, control]); }
  addCurve(point, first, second) { this.commands.push(["curve", point, first, second]); }
  addRect(rect) { this.commands.push(["rect", rect]); }
  addRects(rects) { rects.forEach(rect => this.addRect(rect)); }
  addRoundedRect(rect, cornerWidth, cornerHeight) { this.commands.push(["round", rect, cornerWidth, cornerHeight]); }
  addEllipse(rect) { this.commands.push(["ellipse", rect]); }
  closeSubpath() { this.commands.push(["close"]); }
}

class DrawContext {
  size = new Size(0, 0);
  opaque = true;
  respectScreenScale = false;
  #ops = [];
  #path = [];
  #fill = Color.black();
  #stroke = Color.black();
  #text = Color.black();
  #font = Font.systemFont(17);
  #line = 1;
  #align = "left";
  setFillColor(color) { this.#fill = color; }
  setStrokeColor(color) { this.#stroke = color; }
  setTextColor(color) { this.#text = color; }
  setFont(font) { this.#font = font; }
  setFontSize(size) { this.#font = Object.assign(new Font(this.#font.name, size), { weight: this.#font.weight, italic: this.#font.italic }); }
  setLineWidth(width) { this.#line = width; }
  setTextAlignedLeft() { this.#align = "left"; }
  setTextAlignedCenter() { this.#align = "center"; }
  setTextAlignedRight() { this.#align = "right"; }
  addPath(path) { this.#path = path.commands.slice(); }
  fillPath() { this.#ops.push(["fillPath", this.#path, this.#fill]); this.#path = []; }
  strokePath() { this.#ops.push(["strokePath", this.#path, this.#stroke, this.#line]); this.#path = []; }
  fill(rect) { this.fillRect(rect); }
  stroke(rect) { this.strokeRect(rect); }
  fillRect(rect) { this.#ops.push(["fillRect", rect, this.#fill]); }
  strokeRect(rect) { this.#ops.push(["strokeRect", rect, this.#stroke, this.#line]); }
  fillEllipse(rect) { this.#ops.push(["fillEllipse", rect, this.#fill]); }
  strokeEllipse(rect) { this.#ops.push(["strokeEllipse", rect, this.#stroke, this.#line]); }
  drawText(text, point) { this.#ops.push(["text", String(text), point, this.#text, this.#font, this.#align]); }
  drawTextInRect(text, rect) { this.#ops.push(["textRect", String(text), rect, this.#text, this.#font, this.#align]); }
  drawImageAtPoint(image, point) { this.drawImageInRect(image, new Rect(point.x, point.y, image.size.width, image.size.height)); }
  drawImageInRect(image, rect, rotation = 0) { this.#ops.push(["image", image, rect, rotation]); }
  getImage() {
    if (this.size.width <= 0 || this.size.height <= 0) throw new RangeError("DrawContext size must be positive");
    const scale = this.respectScreenScale ? Device.screenScale() : 1;
    return new Image({ size: new Size(this.size.width * scale, this.size.height * scale),
      draw: this.#ops.slice(), opaque: this.opaque, scale });
  }
}

class UUID { static string() { return __api.call("uuid"); } }

Object.assign(globalThis, { Color, Font, Point, Size, Rect, LinearGradient, Data, Image, Path, DrawContext, UUID });
