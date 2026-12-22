# Ally Battery Glow

A small Windows tray app that colours the thumbstick LEDs on an ROG Xbox Ally X by battery percentage.
It should also work on the ROG Xbox Ally, Ally X and Ally.

| Battery | Colour |
|---|---|
| 90% and above | green |
| 50% | amber |
| 15% and below | red |

These are the defaults. Choose **Colours and levels** in the menu to change them. Levels in between blend smoothly. While charging, the lights spin in a rainbow instead. When the battery is full, or held
at a charge limit, they go back to the battery colour. Untick **Rainbow while charging** in the menu to turn this off.

### Lights only when the battery is low

Choose **Colours and levels** in the menu and untick **High** and **Middle**. Then turn off **Rainbow while charging** if you do not want lights while plugged in.

Low covers its level and below, High covers its level and above, and Middle covers everything in between. Colours fade
into each other, but a colour next to one that is off stays solid.

## Run it

1. Extract the zip to a folder you will keep, such as `Documents\AllyBatteryGlow`.
2. In Armoury Crate SE, turn the lighting on and set it to a static colour.
3. Run `AllyBatteryGlow.exe`. A coloured ring appears in the system tray (it may be behind the `^` arrow).
4. Right-click the ring (or press and hold) and choose **Test colours**. The sticks should sweep from green to red.
5. Tick **Start with Windows** if you want it to run all the time.

To build the exe yourself, quit the app and run `build.bat`. It uses the compiler included in Windows.

## If the LEDs do not change

- If the menu says "LEDs not found", open `%LOCALAPPDATA%\AllyBatteryGlow.log`. It lists the ASUS devices that were found.
- After standby, give it up to a minute. The log records each time the app notices the device waking up.
- If the colour keeps changing back, another app is setting it. Turn off lighting effects and Aura Sync in Armoury Crate SE.

Quitting leaves the last colour on. Change the lighting in Armoury Crate SE to replace it.

## How it works

It checks the battery every 2 seconds and sends ASUS "Aura" HID messages when the colour changes. It also sets the
lights up again once a minute, and several times in the first 30 seconds after standby. The message format comes from the open-source projects
[G-Helper](https://github.com/seerge/g-helper) and [Handheld Daemon](https://github.com/hhd-dev/hhd).
