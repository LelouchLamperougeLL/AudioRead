/**
 * A refreshing OAuth token source shared by every provider: hands out a
 * currently-valid access token, refreshing transparently (single-flight, so
 * concurrent expiries collapse to one refresh + one keychain write) and
 * persisting the result. The refresh response's new refresh token is used when
 * present (Microsoft rotates them) and the old one carried forward otherwise
 * (Google omits it). The refresh uses the client that issued the token (its id
 * and secret when stored, else the provider's default client) and carries the
 * client and granted scopes forward. The token endpoint, the account-label
 * lookup, and the provider name (for error messages) are injected.
 */
import { FileSyncError } from '@/services/sync/file/provider';
import { refreshAccessToken, type FetchFn, type TokenSet } from './tokenEndpoint';
import type { TokenPersistence } from './keychainTokenStore';

export interface PersistedOAuthDeps {
  clientId: string;
  tokenEndpoint: string;
  fetchFn: FetchFn;
  persistence: TokenPersistence;
  /** Provider display name used in auth-error messages. */
  providerLabel: string;
  /** Provider-specific account-label lookup (Google about.get / MS /me). */
  resolveAccountLabel: (accessToken: string, fetchFn: FetchFn) => Promise<string | null>;
  initialTokens?: TokenSet;
  now?: () => number;
}

export class PersistedOAuth {
  private tokens: TokenSet | null;
  private loaded: boolean;
  private refreshInFlight: Promise<TokenSet> | null = null;
  private superseded = false;

  constructor(private readonly deps: PersistedOAuthDeps) {
    this.tokens = deps.initialTokens ?? null;
    this.loaded = deps.initialTokens !== undefined;
  }

  /**
   * A token valid for at least `minValidityMs` more; refreshes early otherwise.
   * `Number.POSITIVE_INFINITY` forces a refresh.
   */
  async getAccessToken(minValidityMs = 0): Promise<string> {
    return (await this.ensureValidTokens(minValidityMs)).accessToken;
  }

  /**
   * A newer connection or a disconnect replaced this token source: a refresh
   * still in flight must not write its token back over what replaced it.
   */
  supersede(): void {
    this.superseded = true;
  }

  async accountLabel(): Promise<string | null> {
    return this.deps.resolveAccountLabel(await this.getAccessToken(), this.deps.fetchFn);
  }

  private now(): number {
    return this.deps.now ? this.deps.now() : Date.now();
  }

  private isValid(tokens: TokenSet, minValidityMs: number): boolean {
    return this.now() + minValidityMs < tokens.expiresAt;
  }

  private async ensureValidTokens(minValidityMs = 0): Promise<TokenSet> {
    if (!this.loaded) {
      this.tokens = await this.deps.persistence.load();
      this.loaded = true;
    }
    if (!this.tokens) {
      throw new FileSyncError(`${this.deps.providerLabel} is not connected`, 'AUTH_FAILED');
    }
    if (this.isValid(this.tokens, minValidityMs)) return this.tokens;
    return this.refresh(minValidityMs);
  }

  private refresh(minValidityMs: number): Promise<TokenSet> {
    if (this.refreshInFlight) return this.refreshInFlight;
    this.refreshInFlight = (async (): Promise<TokenSet> => {
      try {
        if (this.tokens && this.isValid(this.tokens, minValidityMs)) return this.tokens;
        const previous = this.tokens;
        if (!previous?.refreshToken) {
          throw new FileSyncError(
            `${this.deps.providerLabel} session expired; reconnect`,
            'AUTH_FAILED',
          );
        }
        const { refreshToken } = previous;
        const refreshed = await refreshAccessToken(
          {
            refreshToken,
            clientId: previous.clientId ?? this.deps.clientId,
            clientSecret: previous.clientSecret,
            tokenEndpoint: this.deps.tokenEndpoint,
          },
          this.deps.fetchFn,
        );
        const merged: TokenSet = {
          ...refreshed,
          refreshToken: refreshed.refreshToken ?? refreshToken,
          clientId: previous.clientId,
          clientSecret: previous.clientSecret,
          scope: refreshed.scope ?? previous.scope,
        };
        this.tokens = merged;
        if (!this.superseded) await this.deps.persistence.save(merged);
        return merged;
      } finally {
        this.refreshInFlight = null;
      }
    })();
    return this.refreshInFlight;
  }
}
