# Battery Glow

See your handheld's battery level at a glance, from the lights around its thumbsticks.

Battery Glow is two small, free apps that turn stick lights into a battery gauge. They glow green when the battery is full,
fade through amber as it drains, and turn red when it is time to charge. Plug in and they switch to a rainbow.
You can check your battery mid-game without opening a menu.

| Your handheld | App | Instructions |
|---|---|---|
| ROG Xbox Ally X (Windows) | **Ally Battery Glow** | [ally-battery-glow](ally-battery-glow) |
| Retroid Pocket Nova (Android) | **Stick Battery Glow** | [stick-battery-glow](stick-battery-glow) |

**[Download the latest version](https://github.com/KyleAndClaude/battery-glow/releases/latest)**

## What it does

| Battery | Default colour |
|---|---|
| 90% and above | Green |
| 50% | Amber |
| 15% and below | Red |

- **Smooth fade:** colours blend gradually between those levels.
- **Your colours, your levels:** choose the three colours and the battery level for each one.
- **Only when you want it:** switch any colour off. For example, keep only red to have no lights until the battery is low.
- **Rainbow while charging:** the lights go back to the battery colour when charging stops. You can turn this off.
- **Brightness control:** from a subtle glow to full brightness.
- **Starts by itself:** automatic on Android once the app is on, and optional on Windows.
- **Light on resources:** the apps do very little between battery changes.
- **Private:** no ads, no accounts and no internet use.

<img src="docs/stick-battery-glow.png" width="480" alt="Stick Battery Glow settings: on/off switches, brightness, and a colour and battery level for High, Middle and Low">

*Stick Battery Glow on Android*

## Getting started

### ROG Xbox Ally X

1. Download `AllyBatteryGlow.zip` and extract it to a folder you will keep.
2. In Armoury Crate SE, turn the lighting on and set it to a static colour.
3. Run `AllyBatteryGlow.exe`, then right-click (or press and hold) the coloured ring in the system tray for the options.

Windows may show a warning because the app is not signed.

### Retroid Pocket Nova

1. In the Nova's settings, set the stick lights to a solid colour.
2. Download `StickBatteryGlow.apk`, open it and allow the install.
3. Open the app and turn on **Light the sticks by battery level**. No root is needed.

## Will it work on my device?

| Device | Status |
|---|---|
| ROG Xbox Ally X | Tested |
| Retroid Pocket Nova | Tested |
| ROG Xbox Ally, ROG Ally X, ROG Ally | Should work, not tested |
| Other Retroid and AYN handhelds | May work, not tested |

If you try another device, please [open an issue](https://github.com/KyleAndClaude/battery-glow/issues) to say how it went.
Both apps can help if something goes wrong: the Windows app keeps a log, and the Android app has a **Copy diagnostics** button.

## Good to know

- Other lighting apps and animated effects can override the colour. Use a plain static colour in the device's own settings.
- On the Ally, the rainbow spins around each stick. On the Nova, each whole stick changes colour together.

## How it works

The Windows app sends ASUS "Aura" messages to the light controller. The Android app uses the light controls built into
Retroid's firmware. Each app's page has the details and build instructions.

## Credits

These open-source projects showed how the lights are controlled:
[G-Helper](https://github.com/seerge/g-helper), [Handheld Daemon](https://github.com/hhd-dev/hhd),
[Pulse](https://github.com/keiretrogaming/pulse), [Hugminn](https://github.com/Ninte86hl/Hugminn) and
[StickLed](https://github.com/merlone28/StickLed). Battery Glow's code was written from scratch, with help from Claude.

## Licence

[MIT](LICENSE). Free to use, change and share.

These are unofficial apps, not made or endorsed by ASUS, Microsoft, Retroid or AYN. Use them at your own risk.
