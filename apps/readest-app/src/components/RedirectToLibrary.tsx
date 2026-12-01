'use client';

import { useEffect } from 'react';
import { useRouter } from 'next/navigation';

/**
 * Renders nothing and sends the app back to the library. Used by routes that
 * only served the Readest account (sign-in, profile, device linking), which
 * AudioRead does not have, so a stray deep link or history entry lands on the
 * library instead.
 */
export default function RedirectToLibrary() {
  const router = useRouter();
  useEffect(() => {
    router.replace('/library');
  }, [router]);
  return null;
}
