// The whole video: which scene plays when. Times are in frames at 30 a second; cuts sit
// on half-second beats (120 beats a minute) so that a track at that tempo lines up.
import React from 'react';
import {AbsoluteFill, Audio, Sequence, interpolate, staticFile} from 'remotion';
import {Clip, CYAN, Crt, Flash, GOLD, HOT, INK, Lower, MONO, Sfx, Slam} from './kit';
import {End, Features, Intro, Machine} from './scenes';

export const FPS = 30;

// [name, length in frames, what to show]
const SCENES = [
  ['intro', 90, <Intro />],
  ['the building', 120, <>
    <Clip name="fly" from={11.6} rate={0.45} zoom={[1.0, 1.12]} origin="60% 40%" dim={0.12} />
    <Slam at={8} x="5%" align="left" y="28%" size={96} tag="// TARGET">THIS BUILDING</Slam>
    <Slam at={38} x="5%" align="left" y="48%" size={96} tag="// SCAN">IS FULL OF</Slam>
    <Slam at={68} x="5%" align="left" y="72%" size={124} color={GOLD} tilt={-2} tag="// WARNING">LOCKED DOORS</Slam>
  </>],
  ['the door', 60, <>
    <Clip name="room" from={2.0} rate={1.2} zoom={[1.02, 1.14]} />
    <Slam at={6} y="76%" size={120} tag="// LOCK_01">EVERY LOCK</Slam>
  </>],
  ['the computer', 60, <>
    <Clip name="inside" from={6.0} rate={0.5} zoom={[1.0, 1.16]} origin="60% 55%" />
    <Slam at={6} y="76%" size={100} color={GOLD} tag="// MSP430">IS A REAL COMPUTER</Slam>
  </>],
  // the blank prompt is on screen for two thirds of a second: the guess and "Wrong." land at frame 20
  ['guessing', 60, <>
    <Clip name="pin" from={4.4} rate={0.9} zoom={[2.3, 2.5]} origin="0% 0%" />
    <Slam at={24} y="46%" size={260} color={HOT} tilt={-7} tag="// ACCESS DENIED">WRONG.</Slam>
  </>],
  ['so do not guess', 30, <>
    <AbsoluteFill style={{backgroundColor: INK}} />
    <Slam at={2} size={140} color={GOLD} plate={false}>&gt; SO DON'T GUESS_</Slam>
  </>],
  // the debugger, at some length: this is the game
  ['read the code', 75, <>
    <Clip name="dbg2" from={1.0} zoom={[1.5, 1.72]} origin="12% 14%" />
    <Slam at={6} y="78%" size={110} tag="// DISASM">READ THE CODE</Slam>
  </>],
  ['set a breakpoint', 90, <>
    <Clip name="dbg5" from={5.0} rate={2.0} zoom={[1.16, 1.24]} origin="22% 16%" />
    <Lower at={6}>click a line. set a breakpoint.</Lower>
  </>],
  ['run to it', 90, <>
    <Clip name="dbg4" from={11.0} rate={2.0} zoom={[1.16, 1.24]} origin="22% 16%" />
    <Lower at={6} color={GOLD}>run. it stops exactly there.</Lower>
  </>],
  ['watch the registers', 60, <>
    <Clip name="dbg1" from={4.6} zoom={[1.55, 1.8]} origin="96% 10%" />
    <Slam at={6} y="78%" size={94} tag="// REGS">WATCH THE REGISTERS</Slam>
  </>],
  ['step inside', 120, <>
    <Clip name="dbg4" from={29.5} rate={1.5} zoom={[1.16, 1.26]} origin="22% 16%" />
    <Lower at={6}>step inside the check, one instruction at a time</Lower>
  </>],
  ['step break rewind', 60, <>
    <Clip name="dbg3" from={1.0} zoom={[1.04, 1.14]} />
    <Slam at={4} x="19%" y="78%" size={84} tag="// F7">STEP.</Slam>
    <Slam at={20} x="48%" y="78%" size={84} tag="// CLICK">BREAK.</Slam>
    <Slam at={36} x="79%" y="78%" size={84} color={GOLD} tag="// F4">REWIND.</Slam>
  </>],
  ['the machine', 150, <Machine />],
  ['signal on', 45, <>
    <Clip name="corridor" from={5.0} zoom={[1.3, 1.1]} origin="55% 60%" />
    <Sfx name="click.wav" at={3} />
    <Lower at={4} color={HOT}>signal out: 15</Lower>
  </>],
  // The door closing, played backwards, then the real footage of it standing open: the
  // opening itself happens behind the terminal window and was never on camera.
  ['door open', 105, <>
    <Clip name="dooropen" from={0} zoom={[1.3, 1.46]} origin="62% 30%" />
    <Sfx name="door.wav" at={18} />
    <Slam at={30} y="78%" size={130} color={GOLD} tag="// ACCESS GRANTED">YOU'RE IN.</Slam>
  </>],
  ['features', 135, <Features />],
  ['the next lock', 45, <>
    <Clip name="guard" from={1.0} rate={2.4} zoom={[2.3, 2.5]} origin="0% 0%" />
    <Lower at={4}>floor two: the guard wants a name</Lower>
  </>],
  ['climb', 60, <>
    <Clip name="room2" from={4.4} rate={1.2} zoom={[1.02, 1.12]} />
    <Slam at={10} y="76%" size={100} tag="// NEXT">CLIMB TO THE ROOF.</Slam>
  </>],
  ['the building again', 45, <Clip name="fly" from={15.0} rate={1.0} zoom={[1.12, 1.0]} />],
  ['end', 165, <End />],
];

export const TOTAL = SCENES.reduce((sum, scene) => sum + scene[1], 0);

// The music: where in the track to begin so that its beat comes in on the first cut (the
// track's drop is at 23.1 seconds; the first cut is 3 seconds in), and how loud.
const MUSIC = {file: 'music.ogg', startAt: 20.1, volume: 0.7, fadeOut: 75};

export const Promo = () => {
  let start = 0;
  return (
    <AbsoluteFill style={{backgroundColor: 'black', fontFamily: MONO}}>
      <Audio src={staticFile(`audio/${MUSIC.file}`)} startFrom={Math.round(MUSIC.startAt * FPS)}
        volume={(f) => MUSIC.volume * interpolate(f, [0, 8, TOTAL - MUSIC.fadeOut, TOTAL], [0, 1, 1, 0], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'})} />
      {SCENES.map(([name, length, content], i) => {
        const from = start;
        start += length;
        const filmed = !['intro', 'the machine', 'features', 'end', 'so do not guess'].includes(name);
        return (
          <Sequence key={name} name={name} from={from} durationInFrames={length}>
            {content}
            {filmed && <Crt strength={0.7} />}
            {i > 0 && <Flash />}
          </Sequence>
        );
      })}
    </AbsoluteFill>
  );
};
