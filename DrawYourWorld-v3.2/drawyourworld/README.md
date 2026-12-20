# Draw Your World

A Fabric mod for Minecraft Java 26.4. Blocks, items, mobs, water, lava, armor, chests and paintings start out white. Mine or pick something up, or beat a
mob, and a 3D paint screen opens. Everyone in the world sees the drawing.

## Make the .jar with GitHub
Upload the `drawyourworld` folder to the repository. The workflow in `.github/workflows/build.yml` builds it.
Download `draw-your-world` from the finished run in the Actions tab, and use the .jar without "sources" in its name.

## Play
- Needs Fabric Loader 0.20.1 or newer, and Fabric API. Every player and the server need this same version.
- Left-click paints. Drag outside the shape, or with the right button, to turn it.
- Press J for the progress book. Click anything in it to paint it.
- Press B to repaint the mob, painting, water, lava or block you are looking at. If there is nothing in front of you,
  B repaints the item in your hand, or the sky if your hand is empty.
- Swim in water or fill a bucket to unlock it. For lava, fill a bucket.
- Paintings: pick up a painting, hang it, look at it and press B.
- Save your own colors with Save color. Right-click a saved one to remove it. They are kept on your computer, in
  `config/drawyourworld-colors.txt`, and work in every world.
- Blocks show up in their real shape. Blocks and items are normally 32x32. Mobs, armor, chests, paintings and the sky use the size of their own textures.
- Clouds only change shape, not color.
- Drawings are saved in the world's `data` folder, as `drawyourworld.dat`. Drawings from older versions still work, but
  older versions can't open a world that version 3 has saved.
