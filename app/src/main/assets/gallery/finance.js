const currencyPair = String(args.widgetParameter ?? "").trim()
  || String(args.shortcutParameter ?? "").trim()
  || "EUR,USD";
const [base, quote] = currencyPair.split(",").map(value => value.trim().toUpperCase());
if (!/^[A-Z]{3}$/.test(base) || !/^[A-Z]{3}$/.test(quote ?? "") || base === quote) {
  throw new Error("Use two different ISO currency codes, for example EUR,USD.");
}
const request = new Request("https://api.frankfurter.dev/v1/latest?base=" + base + "&symbols=" + quote);
const result = await request.loadJSON();
if (typeof result.rates?.[quote] !== "number") throw new Error("Exchange rate unavailable.");
const widget = new ListWidget();
widget.backgroundColor = new Color("164638");
widget.spacing = 8;
const title = widget.addText(base + " → " + quote);
title.textColor = new Color("9cd8c8");
const number = widget.addText(result.rates[quote].toFixed(4));
number.font = Font.boldSystemFont(34);
number.textColor = Color.white();
const source = widget.addText(result.date + " · Frankfurter");
source.textColor = new Color("9cd8c8");
widget.refreshAfterDate = new Date(Date.now() + 60 * 60 * 1000);
Script.setWidget(widget);
if (config.runsInApp) await widget.presentMedium();
