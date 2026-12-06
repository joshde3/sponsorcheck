/**
 * What the job post itself says about visa sponsorship (D33), shown next to the register answer.
 *
 * The register says whether an employer CAN sponsor (holds a licence). The post says whether
 * they WILL for this job. Both matter: a licensed sponsor may still say "no sponsorship for this
 * role", and a post may promise sponsorship from an employer we can't find on the register.
 *
 * We look at each paragraph and list item on its own (not the page's whole text), so a sentence is
 * read with its own words: "We can sponsor visas." vs "We cannot sponsor visas for this role."
 */
export type PostingStance = 'offers' | 'no-sponsorship' | 'right-to-work';

export interface PostingSignal {
  stance: PostingStance;
  /** The sentence that says it, quoted to the user so they can judge it (at most 160 characters). */
  quote: string;
}

const NEGATION = /\b(no|not|cannot|can't|can’t|unable|don't|don’t|do not|won't|won’t|will not|isn't|isn’t|without)\b/i;
const SPONSOR = /\bsponsor(ship|ing|ed|s)?\b/i;
const VISA_CONTEXT = /\b(visas?|work permits?|skilled worker|immigration|right to work|work authori[sz]ation|relocat\w*)\b/i;
const RIGHT_TO_WORK = /\b(right to work|eligible to work|authori[sz]ed to work|work authori[sz]ation|work permit)\b/i;
const VISA_SUPPORT = /\bvisa (support|assistance|help)\b/i;

/**
 * True when a negation sits close to the keyword: up to 40 characters before it ("we cannot offer
 * visa sponsorship") or 25 after ("sponsorship is not available"). A "not" elsewhere in the sentence
 * ("not remote, but we sponsor visas") doesn't count.
 */
function negatedNear(sentence: string, keyword: RegExp): boolean {
  const match = keyword.exec(sentence);
  if (!match) return false;
  // Only the clause the keyword is in: "not remote, but we sponsor" keeps just " we ".
  const before = sentence.slice(Math.max(0, match.index - 40), match.index).split(/\b(?:but|however|although)\b|[,;]/).pop() ?? '';
  const after = sentence.slice(match.index + match[0].length, match.index + match[0].length + 25);
  return NEGATION.test(before) || NEGATION.test(after);
}

/** Classifies one sentence, or returns null when it isn't about sponsorship. */
export function classifySentence(sentence: string): PostingStance | null {
  const sponsor = SPONSOR.test(sentence) && (VISA_CONTEXT.test(sentence) || /\bsponsorship\b/i.test(sentence));
  if (sponsor) return negatedNear(sentence, SPONSOR) ? 'no-sponsorship' : 'offers';
  if (VISA_SUPPORT.test(sentence)) return negatedNear(sentence, VISA_SUPPORT) ? 'no-sponsorship' : 'offers';
  if (RIGHT_TO_WORK.test(sentence) && /\b(must|need|required?|requires|should|only)\b/i.test(sentence)) return 'right-to-work';
  return null;
}

/**
 * The strongest statement in the post. "No sponsorship" beats "offers" (a post that says both is
 * usually "we sponsor some roles, but not this one"), and both beat a right-to-work requirement.
 */
export function postingSignal(chunks: string[]): PostingSignal | null {
  const order: PostingStance[] = ['no-sponsorship', 'offers', 'right-to-work'];
  let best: PostingSignal | null = null;
  for (const chunk of chunks) {
    for (const sentence of chunk.split(/(?<=[.!?])\s+/)) {
      // Drop leading bullets and emoji ("✅ We can sponsor visas.") so the quote starts with words.
      const clean = sentence.replace(/\s+/g, ' ').trim().replace(/^[^\p{L}\p{N}"“(]+/u, '');
      if (clean.length < 8 || clean.length > 400) continue;
      const stance = classifySentence(clean);
      if (stance && (!best || order.indexOf(stance) < order.indexOf(best.stance))) {
        best = { stance, quote: clean.length > 160 ? `${clean.slice(0, 157)}…` : clean };
      }
    }
  }
  return best;
}

/** The post's text in separate chunks: the JSON-LD description if there is one, else the page. */
export function postingChunks(doc: Document): string[] {
  const description = jsonLdDescription(doc);
  const root = description ? new DOMParser().parseFromString(description, 'text/html') : doc;
  const blocks = [...root.querySelectorAll('p, li, h2, h3, h4, td, dd, span')].slice(0, 2000);
  // Leaf-ish blocks only, so a <div> holding the whole description isn't read as one giant sentence.
  return blocks
    .filter((el) => !el.querySelector('p, li'))
    .map((el) => el.textContent ?? '')
    .filter((t) => t.trim());
}

function jsonLdDescription(doc: Document): string | null {
  for (const script of doc.querySelectorAll('script[type="application/ld+json"]')) {
    try {
      const data = JSON.parse(script.textContent ?? '');
      const items = Array.isArray(data) ? data : [data, ...((data?.['@graph'] as unknown[]) ?? [])];
      for (const item of items) {
        const type = item?.['@type'];
        if ((type === 'JobPosting' || (Array.isArray(type) && type.includes('JobPosting'))) && typeof item.description === 'string') {
          return item.description;
        }
      }
    } catch {
      // ignore broken blocks
    }
  }
  return null;
}

export function detectPosting(doc: Document): PostingSignal | null {
  return postingSignal(postingChunks(doc));
}
