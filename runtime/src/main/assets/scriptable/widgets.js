"use strict";

class WidgetText {
  constructor(text) { this.kind = "text"; this.text = String(text); }
  textColor = null; font = Font.systemFont(16); textOpacity = 1; lineLimit = 0; minimumScaleFactor = 1;
  shadowColor = null; shadowRadius = 0; shadowOffset = new Point(0, 0); url = null;
  alignment = "left";
  leftAlignText() { this.alignment = "left"; }
  centerAlignText() { this.alignment = "center"; }
  rightAlignText() { this.alignment = "right"; }
}
class WidgetDate extends WidgetText {
  constructor(date) { super(""); this.kind = "date"; this.date = new Date(date); }
  style = "date";
  applyDateStyle() { this.style = "date"; }
  applyTimeStyle() { this.style = "time"; }
  applyRelativeStyle() { this.style = "relative"; }
  applyOffsetStyle() { this.style = "offset"; }
  applyTimerStyle() { this.style = "timer"; }
}
class WidgetImage {
  constructor(image) { this.kind = "image"; this.image = image; }
  imageSize = null; cornerRadius = 0; borderWidth = 0; borderColor = null;
  imageOpacity = 1; tintColor = null; url = null; alignment = "left"; mode = "fit";
  leftAlignImage() { this.alignment = "left"; }
  centerAlignImage() { this.alignment = "center"; }
  rightAlignImage() { this.alignment = "right"; }
  applyFittingContentMode() { this.mode = "fit"; }
  applyFillingContentMode() { this.mode = "fill"; }
}
class WidgetSpacer {
  constructor(length) { this.kind = "spacer"; this.length = length ?? null; }
}
class WidgetStack {
  kind = "stack"; axis = "horizontal"; children = []; spacing = 0;
  padding = [0, 0, 0, 0]; size = null; layoutAlignment = "center"; url = null;
  backgroundColor = null; backgroundGradient = null; backgroundImage = null;
  cornerRadius = 0; borderWidth = 0; borderColor = null;
  addText(text) { return this.#add(new WidgetText(text)); }
  addDate(date) { return this.#add(new WidgetDate(date)); }
  addImage(image) { return this.#add(new WidgetImage(image)); }
  addSpacer(length) { return this.#add(new WidgetSpacer(length)); }
  addStack() { return this.#add(new WidgetStack()); }
  #add(child) {
    if (this.children.length >= 100) throw new RangeError("Stack child limit exceeded");
    this.children.push(child); return child;
  }
  layoutHorizontally() { this.axis = "horizontal"; }
  layoutVertically() { this.axis = "vertical"; }
  topAlignContent() { this.layoutAlignment = "start"; }
  centerAlignContent() { this.layoutAlignment = "center"; }
  bottomAlignContent() { this.layoutAlignment = "end"; }
  setPadding(top, leading, bottom, trailing) { this.padding = [top, leading, bottom, trailing]; }
  useDefaultPadding() { this.padding = [0, 0, 0, 0]; }
  addProgress() { return __api.unavailable("WidgetStack.addProgress"); }
  setAction() { return __api.unavailable("WidgetStack.setAction"); }
  addButton() { return __api.unavailable("WidgetStack.addButton"); }
  addRefreshButton() { return __api.unavailable("WidgetStack.addRefreshButton"); }
  addToggle() { return __api.unavailable("WidgetStack.addToggle"); }
}
class ListWidget extends WidgetStack {
  constructor() { super(); this.kind = "widget"; this.axis = "vertical"; this.cornerRadius = 20; this.useDefaultPadding(); }
  refreshAfterDate = null; backgroundStyle = "default";
  get addAccessoryWidgetBackground() { return false; }
  set addAccessoryWidgetBackground(value) { if (value) __api.unavailable("ListWidget.addAccessoryWidgetBackground"); }
  useDefaultPadding() { this.padding = [14, 14, 14, 14]; }
  async presentSmall() { __api.preview(this, "small"); }
  async presentMedium() { __api.preview(this, "medium"); }
  async presentLarge() { __api.preview(this, "large"); }
  async presentExtraLarge() { __api.preview(this, "extraLarge"); }
  async presentExtraLargePortrait() { __api.preview(this, "extraLargePortrait"); }
  async presentAccessoryCircular() { __api.unavailable("ListWidget.presentAccessoryCircular"); }
  async presentAccessoryInline() { __api.unavailable("ListWidget.presentAccessoryInline"); }
  async presentAccessoryRectangular() { __api.unavailable("ListWidget.presentAccessoryRectangular"); }
}
const symbols = Object.assign(Object.create(null), {
  "bolt.fill": "ϟ", "battery.100": "▰", "star.fill": "★", star: "☆", heart: "♡",
  "heart.fill": "♥", "sun.max": "☀", "sun.max.fill": "☀", moon: "☾", "moon.fill": "☾",
  cloud: "☁", "cloud.fill": "☁", calendar: "▦", clock: "◷", globe: "◎",
  checkmark: "✓", "xmark": "×", plus: "+", minus: "−", "arrow.up": "↑", "arrow.down": "↓",
  "arrow.right": "→", "arrow.left": "←", "chevron.right": "›", "chevron.left": "‹",
  "location.fill": "◈", "wifi": "⌁", "terminal": "›_", "doc.text": "≡", "link": "↗"
});
class SFSymbol {
  static named(name) { return symbols[name] ? new SFSymbol(name) : null; }
  constructor(name) { this.name = name; this.font = Font.systemFont(20); }
  applyFont(font) { this.font = font; }
  get image() {
    return new Image({ glyph: symbols[this.name], font: this.font,
      size: new Size(this.font.size * 1.2, this.font.size * 1.2) });
  }
}

for (const weight of ["black", "bold", "heavy", "light", "medium", "regular", "semibold", "thin", "ultraLight"]) {
  const title = weight.charAt(0).toUpperCase() + weight.slice(1);
  SFSymbol.prototype["apply" + title + "Weight"] = function () {
    this.font = Font[weight + "SystemFont"](this.font.size);
  };
}
Object.assign(globalThis, { ListWidget, WidgetStack, WidgetText, WidgetDate, WidgetImage, WidgetSpacer, SFSymbol });
