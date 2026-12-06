import { describe, expect, it } from 'vitest';
import { fetchCheck } from '../src/background/api';

const json = (status: number, body: unknown) =>
  (async () => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })) as typeof fetch;

describe('fetchCheck', () => {
  it('builds the URL with an encoded name', async () => {
    let called = '';
    const spy = (async (url: string) => {
      called = url;
      return new Response('{}', { status: 200 });
    }) as unknown as typeof fetch;
    await fetchCheck('http://api', 'GB', 'Marks & Spencer', spy);
    expect(called).toBe('http://api/v1/check?country=GB&name=Marks+%26+Spencer');
  });

  it('returns the response on 200', async () => {
    const r = await fetchCheck('http://api', 'GB', 'x', json(200, { outcome: 'MATCH' }));
    expect(r).toEqual({ status: 'answer', response: { outcome: 'MATCH' } });
  });

  it('uses the problem-details message on 400', async () => {
    const r = await fetchCheck('http://api', 'GB', 'x', json(400, { status: 400, detail: 'name is longer than 200 characters' }));
    expect(r).toEqual({ status: 'error', error: 'name is longer than 200 characters' });
  });

  it('explains 503 and network failures in plain words', async () => {
    expect(await fetchCheck('http://api', 'NL', 'x', json(503, {}))).toMatchObject({ status: 'error', error: expect.stringContaining('not available') });
    const offline = (async () => {
      throw new TypeError('Failed to fetch');
    }) as typeof fetch;
    expect(await fetchCheck('http://api', 'GB', 'x', offline)).toMatchObject({ status: 'error', error: expect.stringContaining("Couldn't reach") });
  });
});
