const input = args.widgetParameter ?? args.shortcutParameter;
let coordinates = input;
if (!coordinates && config.runsInApp) {
  const alert = new Alert();
  alert.title = "Weather coordinates";
  alert.message = "Enter latitude and longitude separated by a comma.";
  alert.addTextField("Latitude, longitude");
  alert.addAction("Load");
  alert.addCancelAction("Cancel");
  if (await alert.presentAlert() < 0) return;
  coordinates = alert.textFieldValue(0);
}
const [lat, lon] = String(coordinates ?? "").split(",").map(value => value.trim());
if (!lat || !lon || !Number.isFinite(Number(lat)) || !Number.isFinite(Number(lon)) ||
    Math.abs(Number(lat)) > 90 || Math.abs(Number(lon)) > 180) {
  throw new Error("Set the widget parameter to latitude,longitude.");
}
const request = new Request("https://api.open-meteo.com/v1/forecast?latitude=" + encodeURIComponent(lat) +
  "&longitude=" + encodeURIComponent(lon) + "&current=temperature_2m,wind_speed_10m");
const data = await request.loadJSON();
if (!data.current) throw new Error(data.reason ?? "Weather is unavailable for these coordinates.");
const widget = new ListWidget();
widget.backgroundColor = new Color("184b77");
widget.spacing = 7;
const label = widget.addText("CURRENT WEATHER");
label.textColor = new Color("c4e7fd");
label.font = Font.boldSystemFont(11);
const reading = widget.addText(data.current.temperature_2m + " " + data.current_units.temperature_2m);
reading.textColor = Color.white();
reading.font = Font.boldSystemFont(32);
const wind = widget.addText("Wind " + data.current.wind_speed_10m + " " + data.current_units.wind_speed_10m);
wind.textColor = new Color("c4e7fd");
widget.refreshAfterDate = new Date(Date.now() + 30 * 60 * 1000);
Script.setWidget(widget);
if (config.runsInApp) await widget.presentMedium();
