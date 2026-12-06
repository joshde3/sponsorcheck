import { registerFor } from '../shared/countries';
import type { CheckResponse, CheckResult } from '../shared/types';

/**
 * Decides how to answer one check (D29). Kept free of chrome.* so it can be unit-tested.
 *  - no country: ask the user to pick one, instead of quietly assuming the UK
 *  - a country without a register we've imported: say so, and don't call the API
 *  - otherwise: cached answer, or the API
 */
export interface CheckDeps {
  cached(country: string, name: string): Promise<CheckResponse | null>;
  store(country: string, name: string, response: CheckResponse): Promise<void>;
  fetch(country: string, name: string): Promise<CheckResult>;
}

export async function checkCompany(country: string | null, name: string, deps: CheckDeps): Promise<CheckResult> {
  if (!country) return { status: 'unknown-country' };
  if (registerFor(country).kind !== 'register') return { status: 'no-register', country };

  const cached = await deps.cached(country, name);
  if (cached) return { status: 'answer', response: cached };

  const result = await deps.fetch(country, name);
  if (result.status === 'answer') await deps.store(country, name, result.response);
  return result;
}
