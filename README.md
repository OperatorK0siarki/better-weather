# Better Weather (NeoForge 1.21.1)

## Commands (need cheats / operator)
- `/weather lightrain [seconds]`
- `/weather heavyrain [seconds]`
- `/weather hail <size 1-10> [seconds]`
- `/weather rain`, `/weather thunder`, `/weather clear`: vanilla weather, and stops the above

## Build
Upload these files to a new GitHub repository. Open Actions, wait for the build,
then download the `better-weather-neoforge` artifact and put the jar in `mods`.

## Wind
- `/wind <0-600> [n|ne|e|se|s|sw|w|nw|here|degrees]` (direction it blows towards; default: where you look)
- `/wind derecho_force [direction]` (about 3.5 minutes)
- `/wind hurricane_force [direction]` (7 minutes, with a calm eye)
- `/wind off`

Strong winds fell natural trees, break bamboo and, above 150 km/h, exposed glass. Back up your world first.

## New in 1.8.0

- Hand-built trees bend and fall: mixed fence, wall and log trunks with side branches, stairs or slabs on the trunk, fence-post topiaries and small leaf bushes.
- A tree that has leaned stays leaned after the wind.
- New creaking sounds.
- Iron bar poles (bars not joined sideways), bamboo and cactus sway, and above 65 km/h can snap. With Sable installed the top part becomes a physics structure.
- Walking into a banner pushes it.
- Foliage swings much further.
- Above 100 km/h outdoor lanterns can shatter. The broken lantern gives no light and still swings.

## New in 1.9.0

- `/wind derecho_force` now starts with a shelf cloud coming in from upwind. It reaches you after 45 seconds, and rain follows 15 seconds later.
- At 80 blocks the dust and fog under the cloud appear and the roar begins.
- When it hits, sight blurs and clears over about 15 seconds (turn "Menu Background Blur" above 0 in Accessibility or Video settings if you see no blur).
- Leaning and falling trees vary by up to 2 degrees from the wind direction.
- Iron bar poles bend much less than bamboo and trees.
