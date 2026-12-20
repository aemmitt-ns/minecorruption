// The scenes that are drawn rather than filmed.
import React from 'react';
import {AbsoluteFill, interpolate, random, spring, useCurrentFrame, useVideoConfig} from 'remotion';
import {Crt, DIM, GREEN, HEAVY, INK, MONO, RED, Slam, Typed, clamp} from './kit';

const GLYPHS = '01#$%&@<>/\\[]{}=+*?';

/** The name, resolving out of noise one letter at a time. */
export const Title = ({at = 0, size = 190, settle = 26}) => {
  const frame = useCurrentFrame() - at;
  if (frame < 0) return null;
  const name = 'MINECORRUPTION';
  const letters = name.split('').map((ch, i) => {
    const lockAt = 4 + i * (settle / name.length);
    if (frame >= lockAt) return ch;
    return GLYPHS[Math.floor(random(`g-${i}-${Math.floor(frame / 2)}`) * GLYPHS.length)];
  });
  const glow = interpolate(frame, [settle, settle + 12], [60, 22], clamp);
  return (
    <div style={{fontFamily: HEAVY, fontSize: size, letterSpacing: -4, color: GREEN, textShadow: `0 0 ${glow}px ${GREEN}, 6px 0 0 rgba(255,40,60,0.5), -6px 0 0 rgba(40,220,255,0.5)`, whiteSpace: 'nowrap'}}>
      {letters.map((ch, i) => <span key={i} style={{color: i >= 4 ? RED : GREEN}}>{ch}</span>)}
    </div>
  );
};

export const Intro = () => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{backgroundColor: INK}}>
      <div style={{position: 'absolute', left: 90, top: 80}}><Typed text="> ./boot --firmware lock.s" cps={34} size={40} /></div>
      <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center'}}>
        <Title at={24} />
      </AbsoluteFill>
      <Slam at={62} y="72%" size={64} font={MONO} color={GREEN} plate={false}>break in with a debugger</Slam>
      <Crt strength={1.3} />
      {frame < 3 && <AbsoluteFill style={{backgroundColor: 'black'}} />}
    </AbsoluteFill>
  );
};

const LISTING = [
  ['4450', 'mov   #0x44e3, r14'], ['4454', 'mov.b @r15+, r13'], ['4456', 'cmp.b @r14+, r13'], ['4458', 'jnz   0x4462 <bad>'],
  ['445a', 'tst.b r13'], ['445c', 'jnz   0x4454 <next>'], ['445e', 'mov   #0x1, r15'], ['4460', 'ret'],
];
const ORDER = [0, 1, 2, 3, 4, 5, 1, 2, 3, 4, 5, 1, 2, 3, 4, 6, 7];       // the loop goes round, then falls through

/** The machine, drawn: a listing being stepped, registers ticking, and the wire that lights when it is done. */
export const Machine = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();
  const step = Math.min(ORDER.length - 1, Math.floor(frame / 6));
  const line = ORDER[step];
  const done = step === ORDER.length - 1;
  const regs = ['pc', 'sp', 'r13', 'r14', 'r15'].map((name, i) => {
    const value = name === 'pc' ? LISTING[line][0] : name === 'sp' ? '43ec'
      : Math.floor(random(`r-${name}-${step}`) * 65536).toString(16).padStart(4, '0');
    const changed = name !== 'sp' && frame % 6 < 3;
    return {name, value: done && name === 'r15' ? '0001' : value, changed};
  });
  const wireStart = ORDER.length * 6 + 4;
  const wire = interpolate(frame, [wireStart, wireStart + 22], [0, 1], clamp);
  const door = spring({frame: frame - (wireStart + 20), fps, config: {damping: 12, stiffness: 120}});
  return (
    <AbsoluteFill style={{backgroundColor: INK, fontFamily: MONO}}>
      <div style={{position: 'absolute', left: 110, top: 210, width: 1000, border: `3px solid ${DIM}`, padding: '26px 30px', backgroundColor: 'rgba(10,26,16,0.7)'}}>
        <div style={{color: DIM, fontSize: 30, marginBottom: 14}}>check:</div>
        {LISTING.map(([addr, text], i) => (
          <div key={addr} style={{fontSize: 46, lineHeight: '66px', color: i === line ? 'white' : GREEN, backgroundColor: i === line ? '#14401c' : 'transparent', whiteSpace: 'pre', padding: '0 12px'}}>
            {i === line ? '> ' : '  '}{addr}:  {text}
          </div>
        ))}
      </div>
      <div style={{position: 'absolute', left: 1190, top: 210, width: 520, border: `3px solid ${DIM}`, padding: '26px 30px', backgroundColor: 'rgba(10,26,16,0.7)'}}>
        <div style={{color: DIM, fontSize: 30, marginBottom: 14}}>registers</div>
        {regs.map((r) => (
          <div key={r.name} style={{fontSize: 54, lineHeight: '74px', whiteSpace: 'pre', color: r.changed ? '#ffe066' : GREEN}}>{r.name.padEnd(4)} {r.value}</div>
        ))}
      </div>
      {/* the wire out of the back of the computer, and the door at the end of it */}
      <div style={{position: 'absolute', left: 110, top: 950, width: 1400, height: 26, backgroundColor: '#3a0c0a', boxShadow: '0 0 0 4px #1c0605'}}>
        <div style={{width: `${wire * 100}%`, height: '100%', backgroundColor: RED, boxShadow: wire > 0 ? `0 0 34px ${RED}` : 'none'}} />
      </div>
      <div style={{position: 'absolute', left: 1540, top: 760, width: 190, height: 290, border: `8px solid ${wire >= 1 ? GREEN : DIM}`, perspective: 700}}>
        <div style={{width: '100%', height: '100%', backgroundColor: '#9aa3a0', transformOrigin: '0% 50%', transform: `rotateY(${-78 * Math.max(0, door)}deg)`, boxShadow: 'inset 0 0 0 10px #6d7572'}} />
      </div>
      <Slam at={8} x="50%" y="9%" size={96} color="white">FIND THE FLAW.</Slam>
      <Slam at={wireStart + 18} x="50%" y="52%" size={170} color={GREEN} tilt={-3}>OPEN THE DOOR.</Slam>
      <Crt />
    </AbsoluteFill>
  );
};

const CARDS = [
  ['A REAL 16-BIT CPU', 'runs real machine code, 40,000 instructions a second'],
  ['A REAL DEBUGGER', 'step, break, watch memory, run it backwards'],
  ['WRITE YOUR OWN', 'locks in assembly or C, right in the game'],
  ['WIRED TO REDSTONE', 'doors, lamps, pistons, traps: anything'],
];

export const Features = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();
  return (
    <AbsoluteFill style={{backgroundColor: INK, backgroundImage: `linear-gradient(${DIM}22 2px, transparent 2px), linear-gradient(90deg, ${DIM}22 2px, transparent 2px)`, backgroundSize: '80px 80px'}}>
      {CARDS.map(([head, sub], i) => {
        const inn = spring({frame: frame - 6 - i * 16, fps, config: {damping: 14, stiffness: 170}});
        const left = 110 + (i % 2) * 870, top = 130 + Math.floor(i / 2) * 370;
        return (
          <div key={head} style={{position: 'absolute', left, top, width: 830, height: 320, opacity: inn, transform: `translateY(${interpolate(inn, [0, 1], [90, 0])}px) scale(${interpolate(inn, [0, 1], [0.92, 1])})`,
            border: `4px solid ${GREEN}`, backgroundColor: 'rgba(8,22,13,0.92)', padding: '44px 46px', boxSizing: 'border-box', boxShadow: `0 0 50px ${GREEN}33`}}>
            <div style={{fontFamily: HEAVY, fontSize: 62, color: 'white', letterSpacing: -2, lineHeight: 1, whiteSpace: 'nowrap'}}>{head}</div>
            <div style={{fontFamily: MONO, fontSize: 34, color: GREEN, marginTop: 30, lineHeight: '46px'}}>{sub}</div>
          </div>
        );
      })}
      <Slam at={92} y="93%" size={50} font={MONO} color="#ffe066" plate={false}>no mod needed to play. bring a friend.</Slam>
      <Crt />
    </AbsoluteFill>
  );
};

// Where to find it, shown on the end card. Null until there is an address to give out.
const LINK = null;

export const End = () => {
  const frame = useCurrentFrame();
  const fade = interpolate(frame, [0, 10], [0, 1], clamp);
  return (
    <AbsoluteFill style={{backgroundColor: INK, opacity: fade}}>
      <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', top: -110}}>
        <Title at={4} size={170} settle={18} />
      </AbsoluteFill>
      <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', top: 120}}>
        <Typed text={LINK ?? 'play it. break it. build your own.'} at={34} cps={30} size={58} color="white" />
      </AbsoluteFill>
      <Slam at={84} y="80%" size={40} font={MONO} color={GREEN} plate={false}>Minecraft 26.4  ·  Fabric  ·  real firmware, real debugger</Slam>
      <Crt strength={1.3} />
    </AbsoluteFill>
  );
};
