let address = args.shortcutParameter;
if (!address) {
  const dialog = new Alert();
  dialog.title = "Check an HTTPS endpoint";
  dialog.addTextField("https://");
  dialog.addAction("Check");
  dialog.addCancelAction("Cancel");
  if (await dialog.presentAlert() < 0) return;
  address = dialog.textFieldValue(0).trim();
}
const request = new Request(address);
request.method = "HEAD";
const started = Date.now();
await request.load();
console.log(request.response.statusCode + " · " + (Date.now() - started) + " ms");
console.log(JSON.stringify(request.response.headers, null, 2));
