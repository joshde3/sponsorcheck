import type { Verdict } from './wording';

/**
 * The verdict mark shared by the popup and the badge: a round ink stamp, like an entry stamp in a
 * passport, with a tick, a question mark, a cross or a dash in the middle (D31).
 *
 * Built with createElementNS, not innerHTML, for the same reason as the rest of the UI (D26): no
 * HTML strings are ever parsed into a job site's page. Colour comes from CSS `currentColor`, so
 * each surface picks its own tone colours.
 */
const SVG = 'http://www.w3.org/2000/svg';

// 24x24 drawing, stroked. One path per tone; 'pending' is the open ring the CSS spins.
const GLYPHS: Record<Verdict['tone'] | 'pending', string> = {
  yes: 'M7.5 12.5l3 3 6-7',
  maybe: 'M9.6 9.4a2.5 2.5 0 1 1 3.4 2.3c-.7.3-1 .8-1 1.5v.6M12 16.6v.1',
  no: 'M8.5 8.5l7 7M15.5 8.5l-7 7',
  none: 'M8 12h8',
  pending: '',
};

export function stamp(doc: Document, tone: Verdict['tone'] | 'pending'): SVGSVGElement {
  const svg = doc.createElementNS(SVG, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('class', `stamp stamp-${tone}`);
  svg.setAttribute('aria-hidden', 'true'); // the headline next to it says the same thing in words

  if (tone === 'pending') {
    // A faint full ring under the spinning arc, so the mark keeps its shape while it waits.
    const track = doc.createElementNS(SVG, 'circle');
    track.setAttribute('cx', '12');
    track.setAttribute('cy', '12');
    track.setAttribute('r', '10.5');
    track.setAttribute('opacity', '0.25');
    svg.append(track);
  }

  const outer = doc.createElementNS(SVG, 'circle');
  outer.setAttribute('cx', '12');
  outer.setAttribute('cy', '12');
  outer.setAttribute('r', '10.5');
  if (tone === 'pending') {
    outer.setAttribute('class', 'stamp-spin');
    outer.setAttribute('stroke-dasharray', '16 50');
  }
  svg.append(outer);

  if (tone !== 'pending') {
    const inner = doc.createElementNS(SVG, 'circle');
    inner.setAttribute('cx', '12');
    inner.setAttribute('cy', '12');
    inner.setAttribute('r', '8.25');
    inner.setAttribute('stroke-width', '0.75');
    const glyph = doc.createElementNS(SVG, 'path');
    glyph.setAttribute('d', GLYPHS[tone]);
    svg.append(inner, glyph);
  }
  return svg;
}
