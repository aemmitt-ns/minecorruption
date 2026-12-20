// The building blocks every scene uses: colours, fonts, footage, slammed-in text, typed
// text and the screen overlay. The look is a neon terminal: cyan and yellow on near-black,
// with hot pink for anything that is going wrong.
import React from 'react';
import {AbsoluteFill, Audio, OffthreadVideo, Easing, Sequence, interpolate, random, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {loadFont as loadMono} from '@remotion/google-fonts/ShareTechMono';
import {loadFont as loadDisplay} from '@remotion/google-fonts/Orbitron';

export const MONO = loadMono().fontFamily + ', Menlo, monospace';
export const DISPLAY = loadDisplay('normal', {weights: ['900']}).fontFamily + ', "Arial Black", sans-serif';

export const CYAN = '#19f0ff';
export const GOLD = '#fcee0a';
export const HOT = '#ff2a8a';
export const DEEP = '#0c5d6e';
export const INK = '#05060d';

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

// a panel with two corners cut off, the way every screen in this kind of film has them
const cut = (c) => `polygon(${c}px 0, 100% 0, 100% calc(100% - ${c}px), calc(100% - ${c}px) 100%, 0 100%, 0 ${c}px)`;

/**
 * A line of text that lands hard, in a terminal face inside a cut-corner panel. It arrives
 * oversized and torn into offset slices, snaps to size, and leaves a tag above it.
 */
export const Slam = ({children, at = 0, size = 150, color = CYAN, y = '50%', x = '50%', align = 'center', plate = true, tilt = 0, tag}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const land = spring({frame, fps, config: {damping: 13, stiffness: 220, mass: 0.6}});
  const scale = interpolate(land, [0, 1], [1.9, 1]);
  const split = interpolate(frame, [0, 7], [18, 0], clamp);
  const tear = frame < 6 ? (random(`tear-${at}-${frame}`) - 0.5) * 60 : 0;      // the whole line jumps sideways as it lands
  const opacity = interpolate(frame, [0, 2], [0, 1], clamp);
  const shift = align === 'center' ? '-50%' : align === 'right' ? '-100%' : '0%';
  const corner = Math.round(size * 0.22);
  const text = (
    <span style={{fontFamily: MONO, fontSize: size, lineHeight: 1, color, letterSpacing: size * 0.02, textTransform: 'uppercase',
      textShadow: `0 0 ${size * 0.18}px ${color}aa, ${split}px 0 0 ${HOT}, ${-split}px 0 0 ${CYAN}`}}>{children}</span>
  );
  return (
    <div style={{position: 'absolute', left: x, top: y, transform: `translate(${shift}, -50%) translateX(${tear}px) rotate(${tilt}deg) scale(${scale})`,
      transformOrigin: align === 'center' ? '50% 50%' : align === 'right' ? '100% 50%' : '0% 50%', opacity, whiteSpace: 'nowrap'}}>
      {plate ? (
        <div style={{filter: `drop-shadow(0 0 ${size * 0.12}px ${color}99)`}}>
          <div style={{padding: 3, backgroundColor: color, clipPath: cut(corner)}}>
            <div style={{clipPath: cut(corner - 2), backgroundColor: 'rgba(5,6,13,0.9)', padding: `${size * 0.14}px ${size * 0.36}px ${size * 0.16}px`,
              backgroundImage: 'repeating-linear-gradient(0deg, rgba(255,255,255,0.035) 0px, rgba(255,255,255,0.035) 2px, transparent 2px, transparent 6px)'}}>
              <div style={{fontFamily: MONO, fontSize: Math.max(18, size * 0.16), color, opacity: 0.75, marginBottom: size * 0.05, letterSpacing: 3}}>
                {tag ?? '// SYS'} <span style={{color: GOLD}}>▮▮▮</span>
              </div>
              {text}
            </div>
          </div>
        </div>
      ) : text}
    </div>
  );
};

/** Text that types itself out, with a block cursor. */
export const Typed = ({text, at = 0, cps = 28, size = 44, color = CYAN, style}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const shown = Math.min(text.length, Math.floor((frame / fps) * cps));
  const cursor = Math.floor(frame / 8) % 2 === 0 || shown < text.length;
  return (
    <div style={{fontFamily: MONO, fontSize: size, color, whiteSpace: 'pre', textShadow: `0 0 18px ${color}88`, ...style}}>
      {text.slice(0, shown)}<span style={{opacity: cursor ? 1 : 0, color: GOLD}}>█</span>
    </div>
  );
};

/** Scanlines, a vignette, a faint colour cast and the odd glitch bar: the picture is on a worn screen. */
export const Crt = ({strength = 1}) => {
  const frame = useCurrentFrame();
  const flicker = 0.96 + 0.04 * random(`flicker-${frame}`);
  const glitch = random(`glitch-${Math.floor(frame / 3)}`) > 0.86;         // now and then a band of the picture slips
  const bandTop = random(`band-${Math.floor(frame / 3)}`) * 100;
  return (
    <AbsoluteFill style={{pointerEvents: 'none'}}>
      <AbsoluteFill style={{opacity: 0.2 * strength, backgroundImage: 'repeating-linear-gradient(0deg, rgba(0,0,0,0.9) 0px, rgba(0,0,0,0.9) 2px, transparent 2px, transparent 5px)'}} />
      <AbsoluteFill style={{background: 'radial-gradient(ellipse at center, transparent 50%, rgba(3,0,18,0.8) 100%)'}} />
      <AbsoluteFill style={{background: `linear-gradient(120deg, rgba(25,240,255,${0.07 * strength}) 0%, transparent 45%, rgba(255,42,138,${0.08 * strength}) 100%)`, opacity: flicker}} />
      {glitch && <div style={{position: 'absolute', left: 0, right: 0, top: `${bandTop}%`, height: 10 + 30 * random(`h-${frame}`), backgroundColor: 'rgba(25,240,255,0.16)', mixBlendMode: 'screen', transform: `translateX(${(random(`x-${frame}`) - 0.5) * 40}px)`}} />}
      {/* corner marks, like a viewfinder */}
      {[[40, 40, 'top', 'left'], [40, 40, 'top', 'right'], [40, 40, 'bottom', 'left'], [40, 40, 'bottom', 'right']].map(([w, h, v, hz]) => (
        <div key={v + hz} style={{position: 'absolute', [v]: 28, [hz]: 28, width: w, height: h, [`border${v[0].toUpperCase() + v.slice(1)}`]: `3px solid ${CYAN}99`, [`border${hz[0].toUpperCase() + hz.slice(1)}`]: `3px solid ${CYAN}99`}} />
      ))}
    </AbsoluteFill>
  );
};

/** A sound from public/audio, starting at a frame of the scene it is in. */
export const Sfx = ({name, at = 0, volume = 1}) => (
  <Sequence from={at} layout="none">
    <Audio src={staticFile(`audio/${name}`)} volume={volume} />
  </Sequence>
);

/** A flash on a cut. */
export const Flash = ({at = 0, color = '#c8fbff'}) => {
  const frame = useCurrentFrame() - at;
  if (frame < 0 || frame > 5) return null;
  return <AbsoluteFill style={{backgroundColor: color, opacity: interpolate(frame, [0, 5], [0.5, 0], clamp)}} />;
};

/** A caption along the bottom, for when the footage should stay readable. */
export const Lower = ({children, at = 0, color = CYAN}) => {
  const frame = useCurrentFrame() - at;
  const {fps} = useVideoConfig();
  if (frame < 0) return null;
  const inn = spring({frame, fps, config: {damping: 18, stiffness: 160}});
  return (
    <div style={{position: 'absolute', left: 90, bottom: 96, transform: `translateX(${interpolate(inn, [0, 1], [-80, 0])}px)`, opacity: inn, filter: `drop-shadow(0 0 14px ${color}88)`}}>
      <div style={{padding: 3, backgroundColor: color, clipPath: cut(18)}}>
        <div style={{fontFamily: MONO, fontSize: 46, color, backgroundColor: 'rgba(5,6,13,0.92)', padding: '14px 30px', clipPath: cut(16), textTransform: 'uppercase', letterSpacing: 2}}>
          <span style={{color: GOLD}}>&gt;_ </span>{children}
        </div>
      </div>
    </div>
  );
};

export {clamp, cut, Easing};
