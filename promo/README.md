# The promo video

The video is written as code with [Remotion](https://www.remotion.dev): `src/Promo.jsx` is
the timeline (which scene plays when), `src/scenes.jsx` holds the scenes that are drawn
rather than filmed, and `src/kit.jsx` the pieces they share.

Needs Node 18 or newer (`nvm use 22`) and ffmpeg.

    npm install
    npm run studio      # edit with a live preview in the browser
    npm run render      # writes out/minecorruption-promo.mp4

The gameplay clips are not in the repository (they are large). They are cut from screen
recordings into `public/clips/` as 1800x1076, 30 frames a second, cropped to the game
picture; `Promo.jsx` names each clip it uses and where in it to start.

The sound is in the video too: a music track and a few effects, timed in code (`MUSIC` in
`Promo.jsx`, and `<Sfx>` in the scenes). The files are read from `public/audio/` and, like
the clips, are not in the repository: `music.ogg` is whatever track you have the right to
use, and `door.wav` and `click.wav` are short effects. To render without sound, pass
`--muted`.
