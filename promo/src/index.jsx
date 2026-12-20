import React from 'react';
import {Composition, registerRoot} from 'remotion';
import {Promo, FPS, TOTAL} from './Promo';

const Root = () => (
  <Composition id="Promo" component={Promo} durationInFrames={TOTAL} fps={FPS} width={1920} height={1080} />
);

registerRoot(Root);
