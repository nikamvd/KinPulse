# Device screens: adding, connecting, sharing and removing

Approved mockups, 2026-12-22. Pictures are in [`device-screens/`](device-screens/); exact values are in
[`device-screens.html`](device-screens.html). Names, readings and serial numbers in them are made up.

**Status words:** *Coded* means the code exists in `shared-ui`. As of 2026-12-22 these Compose screens had **not been
compiled or seen on a phone**. *Not built* means there is no code yet.

## The idea

| Action | How often | Who does it |
|---|---|---|
| Add | Once | User |
| Connect | Every use | App, by itself |
| Disconnect | When the device turns off | Nobody; it is normal |
| Remove | Rarely | User, with a confirmation |

There is no Connect button anywhere.

## Decisions

- Always choose from a list when adding, even if only one oximeter is found. It prevents adding a neighbour's.
- People match the **last 4 digits** on the label. The app identifies the device by its **full serial number**.
- KinPulse oximeters are listed only in setup mode. Other makes are listed whenever they are in range.
- A shared oximeter asks who is wearing it **every time**. Nothing is saved until someone is chosen.
- Two people's oximeters can stream **at the same time**.
- Removing keeps the readings unless the user chooses to delete them. It works without the device nearby.

## 1. Adding the first oximeter

| # | Screen | Behaviour | Status |
|---|---|---|---|
| 01 | First launch | Shown when no oximeter is saved. Bluetooth isn't used yet, so iOS doesn't ask for permission here | Coded (`HomeScreen`) |
| 02 | Setup mode | Explains the button and why Bluetooth is needed. "Light is blinking" starts the search, which triggers the iOS permission request | Coded (`AddOximeter.kt`) |
| 03 | Choose yours | Live list in a fixed order. A row disappears about 6 s after its device does | Coded |
| 04 | Not found | After 20 s with nothing found | Coded |
| 05 | Connecting | The ring fills step by step | Coded |
| 06 | Who is it for? | Me, someone else, or Several people. Readings go to that person | **Not built** |
| 07 | Ready | Shows the first reading, or appears after 8 s if no finger is in | Coded |

**Where the code differs from the mockups, on purpose:**
- 3 steps instead of 4, because screen 06 isn't built. Make it 4 again with screen 06.
- The name field from screen 06 is on screen 07 for now. Move it back with screen 06.
- Step list on 05: the mockup says "Secure link created". The app has no encrypted pairing yet, so the code must not claim it. It says "Oximeter checked" instead.
- Screen 05 has no Continue button; it moves on by itself.
- Until something is found, screen 03 says "Looking for your oximeter" and shows a larger radar, so the space for the list isn't empty. "I don't see mine" goes to screen 04, which also appears by itself if nothing is found.

## 2. Every day

| # | Screen | Behaviour | Status |
|---|---|---|---|
| 08 | Oximeter off | Calm grey orb: "Put on the oximeter to start". After a drop, show "reconnecting" for 15 s first | Coded |
| 09 | Live | Connected by itself. Shows whose reading it is | Coded, without the "Saving to" row (needs people) |
| 10 | Bluetooth off | Says what to do. Noticed within about 10 s | Coded, without the Open Settings button |

## 3. Several oximeters or people

| # | Screen | Behaviour | Status |
|---|---|---|---|
| 11 | Switch person | Opens from the round initial on Home. Shows each person's live value or last reading | **Not built** |
| 12 | Who is wearing it? | Appears each time a shared oximeter connects. The value shows, but isn't saved. "Just look, don't save" is allowed. Nobody is preselected | **Not built** |
| 13 | Devices | All saved oximeters with their state | Coded, without the person's name |

**Needed before building 11, 12 and 06:**
1. A list of people, saved on the phone.
2. **A person on every reading**, spot-check and session. Today they carry only `deviceKey`, and the database links readings only to a device. If a device changes hands, its old readings must stay with the first person.
3. Several connections at once. `AppController` runs one at a time.

## 4. Removing

| # | Screen | Behaviour | Status |
|---|---|---|---|
| 14 | Device details | Rename, pause automatic connection, see the serial number, remove | Coded, without "Used by" |
| 15 | Remove? | "Keep the readings" is preselected. The button text changes when deleting. The choice is hidden if there are no readings | Coded |
| 16 | Removed | Tips for giving the device away | Coded, without the iPhone "Forget This Device" step, which applies only once encrypted pairing exists |

## The simulator

It stands in for the real oximeter. The Control tab has a **Device label** card with the large 4 digits, the full serial
(tap to edit), **Setup mode** (2 minutes, with a countdown) and **New oximeter** (creates a new serial). There is no mockup;
it uses the simulator's own amber style.

## Assumptions about real hardware

Not decided yet: hold the button 3 s for setup mode, hold 10 s to reset, a blinking light, a 4-digit label on the back.
Update screens 02, 04 and 16 if these change.

## Check on the phones

1. Fresh install: Home offers "Add oximeter", and iOS hasn't asked for Bluetooth yet.
2. Simulator without setup mode: it doesn't appear in the list. Turn setup mode on: it appears with the right 4 digits.
3. Add it, name it, see a live reading.
4. Close and reopen KinPulse: it connects by itself.
5. Stop the simulator: "reconnecting", then calm "off". Start it: connects by itself.
6. **New oximeter** on the simulator: KinPulse doesn't connect to it until it is added.
7. Add that one too. Switch between serials by typing them: the right name appears each time.
8. Two serials with the same last 4 digits: KinPulse connects only to the saved one.
9. Turn Bluetooth off and on.
10. Pause automatic connection, then turn it back on.
11. Remove while connected, and remove while the simulator is stopped, with and without keeping readings.
12. Large text size, Reduce Motion, and VoiceOver on the Add flow.
