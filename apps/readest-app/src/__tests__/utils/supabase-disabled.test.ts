// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.resetModules();
  localStorage.clear();
  fetchMock.mockReset();
  fetchMock.mockImplementation(async () => new Response('{}', { status: 200 }));
  vi.stubGlobal('fetch', fetchMock);
  // The build no longer carries Readest Cloud defaults; make sure a stray
  // env var from the host can't configure a project either.
  vi.stubEnv('SUPABASE_URL', '');
  vi.stubEnv('NEXT_PUBLIC_SUPABASE_URL', '');
  vi.stubEnv('SUPABASE_ANON_KEY', '');
  vi.stubEnv('NEXT_PUBLIC_SUPABASE_ANON_KEY', '');
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe('supabase without a configured project (AudioRead)', () => {
  it('loads without Readest Cloud defaults and reports itself unconfigured', async () => {
    const { supabase, isSupabaseConfigured } = await import('@/utils/supabase');
    expect(isSupabaseConfigured).toBe(false);
    expect(supabase).toBeDefined();
  });

  it('keeps no session and never reaches the network', async () => {
    const { supabase } = await import('@/utils/supabase');
    const { data } = await supabase.auth.getSession();
    expect(data.session).toBeNull();

    await supabase.auth
      .signInWithPassword({ email: 'a@b.c', password: 'x' })
      .catch(() => undefined);
    await Promise.resolve(supabase.from('books').select('*')).catch(() => undefined);

    expect(fetchMock).not.toHaveBeenCalled();
  });
});
