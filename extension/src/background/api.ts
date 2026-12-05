import type { CheckResponse, CheckResult } from '../shared/types';

/**
 * Calls GET /v1/check (D21) and turns every failure into a short message the user can read.
 * Errors are never cached: a network blip shouldn't stick for 24 hours.
 */
export async function fetchCheck(
  apiBase: string,
  country: string,
  name: string,
  fetchFn: typeof fetch = fetch,
): Promise<CheckResult> {
  const url = `${apiBase}/v1/check?${new URLSearchParams({ country, name })}`;
  let res: Response;
  try {
    // 10 s is generous for a 1 ms query; it stops a hung connection leaving the badge on "Checking…".
    res = await fetchFn(url, { signal: AbortSignal.timeout(10_000) });
  } catch {
    return { ok: false, error: "Couldn't reach Sponsor Check. Check your connection and try again." };
  }
  if (res.ok) return { ok: true, response: (await res.json()) as CheckResponse };

  // The API answers errors as RFC 9457 problem details: {"status":400,"detail":"..."}.
  const detail = await res
    .json()
    .then((body: { detail?: string }) => body.detail)
    .catch(() => undefined);
  if (res.status === 503) return { ok: false, error: 'Register data for this country is not available yet.' };
  if (res.status === 400) return { ok: false, error: detail ?? 'That name could not be checked.' };
  return { ok: false, error: `Sponsor Check had a problem (HTTP ${res.status}). Try again later.` };
}
