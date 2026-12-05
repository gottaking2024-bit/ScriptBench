const size = Device.screenResolution();
const info = {
  model: Device.model(),
  android: Device.systemVersion(),
  pixels: size.width + " × " + size.height,
  scale: Device.screenScale(),
  languages: Device.preferredLanguages(),
  powerSaver: Device.isLowPowerModeEnabled()
};
console.log(JSON.stringify(info, null, 2));
