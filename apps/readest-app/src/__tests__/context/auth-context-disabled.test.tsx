import { afterEach, describe, expect, it } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import { AuthProvider, useAuth } from '@/context/AuthContext';

const Probe = () => {
  const { user, token } = useAuth();
  return <div data-testid='probe'>{`${user === null}:${token === null}`}</div>;
};

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe('AuthProvider (AudioRead has no accounts)', () => {
  it('never reports a signed-in user, even with a stored Readest session', () => {
    localStorage.setItem('token', 'stale-token');
    localStorage.setItem('refresh_token', 'stale-refresh');
    localStorage.setItem('user', JSON.stringify({ id: 'u1' }));

    render(
      <AuthProvider>
        <Probe />
      </AuthProvider>,
    );

    expect(screen.getByTestId('probe').textContent).toBe('true:true');
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('refresh_token')).toBeNull();
    expect(localStorage.getItem('user')).toBeNull();
  });
});
