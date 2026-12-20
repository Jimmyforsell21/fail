# Draw Your World

A Fabric mod for Minecraft Java 26.4. Blocks, items, mobs, water and lava start out white. Mine or pick something up, or beat a
mob, and a 3D paint screen opens. Everyone in the world sees the drawing.

## Make the .jar with GitHub
Upload the `drawyourworld` folder to the repository. The workflow in `.github/workflows/build.yml` builds it.
Download `draw-your-world` from the finished run in the Actions tab, and use the .jar without "sources" in its name.

## Play
- Needs Fabric Loader 0.20.1 or newer, and Fabric API. Every player and the server need this same version.
- Left-click paints. Drag outside the shape, or with the right button, to turn it.
- Press B to repaint the mob, water, lava or block you are looking at. Look at the sky to repaint the item in your hand.
- Swim in water or fill a bucket to paint it. For lava, fill a bucket. Painted water and lava stop moving.
- Blocks and items are 32x32. Mobs use the size of their own texture.
- Wool, saddles, glowing eyes and other extra layers on mobs keep their normal look.
- Drawings are saved in the world's `data` folder, as `drawyourworld.dat`. Drawings from version 1 still work.
