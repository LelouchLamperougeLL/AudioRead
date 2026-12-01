'use client';

import { createContext, useContext, useEffect, useMemo, ReactNode } from 'react';
import type { User } from '@supabase/supabase-js';

interface AuthContextType {
  token: string | null;
  user: User | null;
  login: (token: string, user: User) => void;
  logout: () => void;
  refresh: () => Promise<boolean>;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

// Keys the Readest account session used to keep in localStorage.
const SESSION_STORAGE_KEYS = ['token', 'refresh_token', 'user'] as const;

const noop = () => {};
const refreshNothing = async () => false;

/**
 * AudioRead has no accounts: nobody ever signs in, so `user` and `token` are
 * always null and every account-only code path stays dormant. The provider
 * keeps Readest's interface so callers compile unchanged. A session left in
 * localStorage by an older build is dropped, so it can never unlock a cloud
 * path.
 */
export const AuthProvider = ({ children }: { children: ReactNode }) => {
  useEffect(() => {
    for (const key of SESSION_STORAGE_KEYS) localStorage.removeItem(key);
  }, []);

  const value = useMemo<AuthContextType>(
    () => ({ token: null, user: null, login: noop, logout: noop, refresh: refreshNothing }),
    [],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};

export const useAuth = (): AuthContextType => {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used within AuthProvider');
  return context;
};
