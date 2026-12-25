# Ligxting

Concert, theatre, backstage and studio lighting for **Minecraft 1.20.4 (Fabric)**.

## Build on GitHub
1. Make a new repository and upload everything in this folder, keeping the folder structure.
2. Check that `.github/workflows/build.yml` is there. It is a hidden folder and some computers skip it.
   If it is missing: **Add file > Create new file**, type `.github/workflows/build.yml` as the name, paste the contents in.
3. Open the **Actions** tab and wait for the build to finish (run it with **Run workflow** if it has not started).
4. Download **ligxting-jar** from the bottom of the finished run and unzip it.
5. Put `ligxting-1.0.0.jar` (not the sources jar) in your `mods` folder with **Fabric API**.

## Controls
| Action | Result |
|---|---|
| Right click, empty hand | On / off |
| Right click with dye | Change colour (dye is not used up) |
| Sneak + right click, empty hand | Static, Sweep, Circle, Rainbow (beam lights) |
| Redstone signal | On while powered |
| Control desk | The same three actions for every light within 16 blocks |

Lights point away from the surface you place them on: floor = up, ceiling = down, wall = outwards.
All blocks are in the **Ligxting** creative tab. There are no crafting recipes yet.

**Flashing lights:** the Strobe flashes twice a second, and beam lights move and change colour.

## Lights
- **Concert:** Moving Head Spot, Moving Wash Head, Beam Bar, Laser Projector, PAR Can, Strobe, Blinder, LED Bar
- **Theatre:** Fresnel, Profile Spot, Followspot, Footlight, Cyc Light
- **Backstage:** Work Light, Cage Light, Vanity Light, Exit Sign
- **Studio:** Softbox, Studio LED Panel, Ring Light, On Air Sign
- **Extras:** Truss, Light Stand, Lighting Control Desk
