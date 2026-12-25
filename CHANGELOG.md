Please report bugs on [GitHub](https://github.com/Henner4746/FlightAssistant/issues). This is an unofficial fork, so please don't report its problems to the original FlightAssistant project.

## Changes in 3.2.1

- Added support for Minecraft 26.4.1
- Do a Barrel Roll integration is not available on 26.4.1 yet, because there is no release of that mod for 26.4
- Fixed the landing thrust of a flight plan being reset to 0% when opening the arrival screen after loading the plan or discarding changes
- Fixed some takeoff thrust values (53% and 59%) being shown 1% too low after loading a flight plan

## Changes in 3.2.0

- Added support for Minecraft 26.3
- Fixed a crash when opening the FlightAssistant setup screen or its menus while in a world ("Can only blur once per frame")
- The 26.2 version is now built against the real 26.2 versions of Fabric API, YetAnotherConfigLib and Architectury API
- Declared all required dependencies (YetAnotherConfigLib, Architectury API) so launchers install them automatically

### Minecraft 26.3 specifics

- Default key bindings were adapted to the new input system in 26.3 (Numpad Enter, Numpad 0, Numpad ., arrow keys, Caps Lock, Left Alt)
- Saving and loading flight plans now uses the system file dialog provided by 26.3
