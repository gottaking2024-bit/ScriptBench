let input = args.shortcutParameter;
if (input == null) {
  const dialog = new Alert();
  dialog.title = "Encode text as Base64";
  dialog.addTextField("Text");
  dialog.addAction("Encode");
  dialog.addCancelAction("Cancel");
  if (await dialog.presentAlert() < 0) return;
  input = dialog.textFieldValue(0);
}
const encoded = Data.fromString(String(input)).toBase64String();
console.log(encoded);
Script.setShortcutOutput(encoded);
