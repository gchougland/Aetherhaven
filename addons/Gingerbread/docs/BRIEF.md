# Gingerbread town look: brief

A separate asset pack (no Java) that adds a `gingerbread` building style to Aetherhaven: a frosted gingerbread
version of each core building, plus the candy blocks and furniture they are built from.

## What it should feel like

A town of iced gingerbread houses on a winter table: warm baked brown walls, thick white icing piped along every
edge and dripping off the eaves, gumdrops on the ridges, candy-cane posts, peppermint discs as round windows and
badges, chocolate and wafer floors inside. Cosy and bright, never gaudy: the brown and the white carry each
building; red, pink, green and violet candy is the accent, a few touches per face.

## Rules for every building

- **Same job, same equipment.** Each version is a style variant (`countsAsConstructionId` = the core id,
  `styleId` = `gingerbread`). It keeps the core building's functional blocks (management block, storage, benches,
  shop displays, beacons, ledger desk, museum door) and the same villager spot tags. Only walls, roofs, trim, floors
  and decorative furniture are candy.
- **Shops are walk-in shops** with the displays their stock list asks for (`ShopStock`), never shop plates.
- **Silhouette:** steep frosted gable roofs, a white icing ridge with a row of gumdrops, icing drips under the
  eaves, candy-cane posts at the corners, a peppermint disc over the door.
- **Inside:** chocolate-tile or wafer floors, gingerbread-brick walls, warm light from glowdrops.
- **Palette:** gingerbread browns, icing off-white with cool lavender shadows, candy red, gumdrop pink, spring
  green and violet. No gold or teal.

## Blocks (custom paint, vanilla shapes where a shape exists)

Gingerbread (block, bricks, stairs, half, roof), frosting (block, frosted roof, half), candy stripe (block and
beam), peppermint, chocolate tiles, wafer planks, sugar glass.

## Furniture and props (custom models)

Gumdrop (several colours), glowdrop light, candy cane, icing drips, cookie table, gumdrop stool, gingerbread bed.

## Scope

The 30 main constructions of the plot creator plus the House, Furniture Shop, Clown Tent and Spook House.
Systems that are more than one prefab (Community Center restoration stages, Festival Square looks, Museum,
Hunter's Lodge arena) are done last and reported separately.

## Known limit

The town-look picker (after founding, `/aetherhaven town style`) is a fixed list in Aetherhaven's Java. Without
a core change, `gingerbread` shows in the plot bench's style filter and its buildings can be crafted, but it
cannot be chosen as the whole town's look.
