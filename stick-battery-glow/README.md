# Stick Battery Glow

Colours the stick lights on a Retroid Pocket Nova by battery level, with a rainbow while charging. No root needed.

| Battery | Colour |
|---|---|
| 90% and above | green |
| 50% | amber |
| 15% and below | red |

These levels are the defaults. Each one has a slider in the app, in steps of 5%, and the colours blend in between.

Tested and working on a Retroid Pocket Nova. Other Retroid and AYN handhelds with the same light settings may also work, but have not been tested.

### Lights only when the battery is low

Tap **High** and choose **No light**, then do the same for **Middle**. Then turn off **Rainbow while charging** if you do not want lights while plugged in.

Low covers its level and below, High covers its level and above, and Middle covers everything in between. Colours fade
into each other, but a colour next to one that is off stays solid.

## Install

1. In the Nova's own settings, set the stick lights to a solid colour, not an animated effect.
2. Copy `StickBatteryGlow.apk` to the Nova, open it and allow the install.
3. Open the app and turn on **Light the sticks by battery level**.
4. Try **Test colours** and **Test rainbow**.

Turning the app off puts your own light settings back. Turn it off before uninstalling. It starts again after a restart.

## How it works

Steady colours are set through Retroid's own light settings (`joystick_led_light_picker_color`,
`joystick_light_enabled`, `led_light_brightness_percent`), using the firmware's `PServerBinder` service. The rainbow
writes to the `sn3112` LED driver if the device has it, and otherwise changes the light settings twice a second.
The interface was learned from [Pulse](https://github.com/keiretrogaming/pulse),
[Hugminn](https://github.com/Ninte86hl/Hugminn) and [StickLed](https://github.com/merlone28/StickLed). No code was copied.

## Build

Run `KEYSTORE_PASSWORD=<your password> ./build.sh <Android 13 framework jar>`; the script lists what it needs. The first
build makes a signing key, `signing.jks`. Keep it private and safe, and never publish it: updates only install over the top
if they are signed with the same key. The tests in `test` run with Robolectric.
