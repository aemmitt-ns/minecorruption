// The building blocks every scene uses: colours, footage, slammed-in words, typed text
// and the CRT overlay.
import React from 'react';
import {AbsoluteFill, OffthreadVideo, Easing, interpolate, random, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';

export const GREEN = '#46eb6e';
export const DIM = '#1e7837';
export const RED = '#ff463c';
export const INK = '#050a08';
export const MONO = 'Menlo, "SF Mono", Monaco, monospace';
export const HEAVY = '"Arial Black", "Helvetica Neue", Impact, sans-serif';

const clamp = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'};

/** A piece of gameplay footage, filling the frame, with a slow push in (or out). */
export const Clip = ({name, from = 0, rate = 1, zoom = [1.04, 1.12], origin = '50% 50%', dim = 0, length}) => {
  const frame = useCurrentFrame();
  const {fps, durationInFrames} = useVideoConfig();
  const span = length ?? durationInFrames;
  const scale = interpolate(frame, [0, span], zoom, clamp);
  return (
    <AbsoluteFill style={{backgroundColor: 'black', overflow: 'hidden'}}>
      <OffthreadVideo src={staticFile(`clips/${name}.mp4`)} startFrom={Math.round(from * fps)} playbackRate={rate} muted
        style={{width: '100%', height: '100%', objectFit: 'cover', transform: `scale(${scale})`, transformOrigin: origin}} />
      {dim > 0 && <AbsoluteFill style={{backgroundColor: `rgba(0,0,0,${dim})`}} />}
    </AbsoluteFill>
  );
};

/** A word or two that lands hard: oversized, then snapping to size, with a colour-split edge that settles. */
export const Slam = ({children, at = 0, size = 150, color = 'white', y = '50%', x = '50%', align = 'center', plate = true, font = HEAVY, tilt = 0}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const land = spring({frame, fps, config: {damping: 13, stiffness: 220, mass: 0.6}});
  const scale = interpolate(land, [0, 1], [2.2, 1]);
  const split = interpolate(frame, [0, 6], [14, 0], clamp);
  const opacity = interpolate(frame, [0, 2], [0, 1], clamp);
  const shift = align === 'center' ? '-50%' : align === 'right' ? '-100%' : '0%';
  return (
    <div style={{position: 'absolute', left: x, top: y, transform: `translate(${shift}, -50%) rotate(${tilt}deg) scale(${scale})`,
      transformOrigin: align === 'center' ? '50% 50%' : align === 'right' ? '100% 50%' : '0% 50%', opacity, whiteSpace: 'nowrap'}}>
      <span style={{fontFamily: font, fontSize: size, lineHeight: 1, color, letterSpacing: font === HEAVY ? -3 : 0,
        padding: plate ? '10px 34px 16px' : 0, backgroundColor: plate ? 'rgba(5,10,8,0.86)' : 'transparent',
        textShadow: `${split}px 0 0 rgba(255,40,60,0.9), ${-split}px 0 0 rgba(40,220,255,0.9)`,
        boxShadow: plate ? `0 0 0 3px ${color === 'white' ? GREEN : color}` : 'none'}}>{children}</span>
    </div>
  );
};

/** Text that types itself out, with a block cursor. */
export const Typed = ({text, at = 0, cps = 28, size = 44, color = GREEN, style}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const shown = Math.min(text.length, Math.floor((frame / fps) * cps));
  const cursor = Math.floor(frame / 8) % 2 === 0 || shown < text.length;
  return (
    <div style={{fontFamily: MONO, fontSize: size, color, whiteSpace: 'pre', textShadow: `0 0 18px ${color}88`, ...style}}>
      {text.slice(0, shown)}<span style={{opacity: cursor ? 1 : 0}}>█</span>
    </div>
  );
};

/** Scanlines, a vignette and a faint flicker over everything: the picture is on an old tube. */
export const Crt = ({strength = 1}) => {
  const frame = useCurrentFrame();
  const flicker = 0.96 + 0.04 * random(`flicker-${frame}`);
  return (
    <AbsoluteFill style={{pointerEvents: 'none'}}>
      <AbsoluteFill style={{opacity: 0.22 * strength, backgroundImage: 'repeating-linear-gradient(0deg, rgba(0,0,0,0.9) 0px, rgba(0,0,0,0.9) 2px, transparent 2px, transparent 5px)'}} />
      <AbsoluteFill style={{background: 'radial-gradient(ellipse at center, transparent 55%, rgba(0,0,0,0.75) 100%)'}} />
      <AbsoluteFill style={{backgroundColor: `rgba(70,235,110,${0.035 * strength})`, opacity: flicker}} />
    </AbsoluteFill>
  );
};

/** A single-frame white-green flash on a cut. */
export const Flash = ({at = 0, color = '#d8ffe2'}) => {
  const frame = useCurrentFrame() - at;
  if (frame < 0 || frame > 5) return null;
  return <AbsoluteFill style={{backgroundColor: color, opacity: interpolate(frame, [0, 5], [0.5, 0], clamp)}} />;
};

/** A caption along the bottom, for when the footage should stay readable. */
export const Lower = ({children, at = 0, color = GREEN}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const inn = spring({frame, fps, config: {damping: 18, stiffness: 160}});
  return (
    <div style={{position: 'absolute', left: 90, bottom: 96, transform: `translateX(${interpolate(inn, [0, 1], [-80, 0])}px)`, opacity: inn}}>
      <div style={{fontFamily: MONO, fontSize: 46, color, backgroundColor: 'rgba(5,10,8,0.9)', padding: '14px 26px', borderLeft: `8px solid ${color}`}}>{children}</div>
    </div>
  );
};

export {clamp, Easing};
