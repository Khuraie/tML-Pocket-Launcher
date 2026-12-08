import { useEffect, useState } from 'react';
import dance from '../../../../../android/app/src/main/res/raw/loading_anime_dance.webp?url';
import stillDance from './loading-dance-still.webp';
import tmlDance from '../../../../../android/app/src/main/res/raw/loading_dance_tml.webp?url';
import glassDance from '../../../../../android/app/src/main/res/raw/loading_dance_glass.webp?url';
import tmlStill from './loading-dance-tml-still.webp';
import glassStill from './loading-dance-glass-still.webp';
import type { Preferences } from '../../domain/types';
import { readAnimation } from './animation-store';

import glassScene from '../../../../../android/app/src/main/res/drawable-nodpi/loading_scene_glass.webp';
import liquidScene from '../../../../../android/app/src/main/res/drawable-nodpi/loading_scene_liquid.webp';
import tmlScene from '../../../../../android/app/src/main/res/drawable-nodpi/loading_scene_tml.webp';

const scenes = { liquid: liquidScene, tml: tmlScene, default: glassScene };
const dances = {
  liquid: { animation: dance, still: stillDance },
  tml: { animation: tmlDance, still: tmlStill },
  default: { animation: glassDance, still: glassStill },
};

export function LaunchEmblem({ animate = false, custom = false, theme, background = false }: {
  animate?: boolean; custom?: boolean; background?: boolean; theme: Preferences['themeStyle'];
}) {
  const builtin = dances[theme];
  const [art, setArt] = useState({ src: '', video: false });
  const [reduced, setReduced] = useState(() => matchMedia('(prefers-reduced-motion: reduce)').matches);
  useEffect(() => {
    const query = matchMedia('(prefers-reduced-motion: reduce)');
    const update = () => setReduced(query.matches);
    query.addEventListener('change', update);
    return () => query.removeEventListener('change', update);
  }, []);
  const playing = animate && !reduced;
  useEffect(() => {
    if (!custom) return;
    let revision = 0;
    let url = '';
    const refresh = async () => {
      const current = ++revision;
      const data = await readAnimation(background ? 'background' : 'selected').catch(() => undefined);
      if (current !== revision) return;
      URL.revokeObjectURL(url);
      url = data ? URL.createObjectURL(playing ? data.image : data.still) : '';
      setArt({ src: url, video: playing && data?.image.type === 'video/mp4' });
    };
    void refresh();
    const event = background ? 'launcher:loading-background' : 'launcher:loading-animation';
    window.addEventListener(event, refresh);
    return () => {
      ++revision;
      URL.revokeObjectURL(url);
      window.removeEventListener(event, refresh);
    };
  }, [custom, playing, background]);
  return <div className={background ? 'game-launch-backdrop' : 'game-launch-emblem'} aria-hidden="true">
    {custom && art.src ? (art.video ? <video src={art.src} autoPlay muted loop playsInline /> : <img src={art.src} alt="" />)
      : <img src={background ? scenes[theme] : playing ? builtin.animation : builtin.still} alt="" />}
  </div>;
}
