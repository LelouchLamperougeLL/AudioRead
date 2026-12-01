import { createClient } from '@supabase/supabase-js';
import { getRuntimeConfig } from '@/services/runtimeConfig';
import { withAuthRequestTimeout } from './authRequestTimeout';

// AudioRead has no account server and never talks to Readest Cloud. A Supabase
// project is used only when one is configured explicitly (a self-hosted
// server). Otherwise the client below is inert: it keeps no session and every
// request it would make is rejected on the device, before any network I/O.
const configuredUrl =
  getRuntimeConfig()?.supabaseUrl ||
  process.env['SUPABASE_URL'] ||
  process.env['NEXT_PUBLIC_SUPABASE_URL'] ||
  '';
const configuredAnonKey =
  getRuntimeConfig()?.supabaseAnonKey ||
  process.env['SUPABASE_ANON_KEY'] ||
  process.env['NEXT_PUBLIC_SUPABASE_ANON_KEY'] ||
  '';

export const isSupabaseConfigured = !!configuredUrl && !!configuredAnonKey;

// Placeholder for the inert client. It is never contacted: disabledFetch
// rejects every request first.
const DISABLED_SUPABASE_URL = 'http://supabase.invalid';

const supabaseUrl = isSupabaseConfigured ? configuredUrl : DISABLED_SUPABASE_URL;
const supabaseAnonKey = isSupabaseConfigured ? configuredAnonKey : 'disabled';

const disabledFetch: typeof fetch = async () => {
  throw new TypeError('Supabase is not configured');
};

// PostgREST retries a failed GET with backoff (about 7 s in all). The inert
// client's requests can never succeed, so they must fail at once.
const disabledDb = { retry: false };

const authFetch = withAuthRequestTimeout((input, init) => fetch(input, init));

export const supabase = createClient(
  supabaseUrl,
  supabaseAnonKey,
  isSupabaseConfigured
    ? { global: { fetch: authFetch } }
    : {
        auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
        db: disabledDb,
        global: { fetch: disabledFetch },
      },
);

export const createSupabaseClient = (accessToken?: string) => {
  return createClient(supabaseUrl, supabaseAnonKey, {
    global: {
      headers: accessToken
        ? {
            Authorization: `Bearer ${accessToken}`,
          }
        : {},
      ...(isSupabaseConfigured ? {} : { fetch: disabledFetch }),
    },
    ...(isSupabaseConfigured ? {} : { db: disabledDb }),
  });
};

export const createSupabaseAdminClient = () => {
  const supabaseAdminKey = process.env['SUPABASE_ADMIN_KEY'] || '';
  return createClient(supabaseUrl, supabaseAdminKey, {
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
    },
    ...(isSupabaseConfigured ? {} : { db: disabledDb, global: { fetch: disabledFetch } }),
  });
};
