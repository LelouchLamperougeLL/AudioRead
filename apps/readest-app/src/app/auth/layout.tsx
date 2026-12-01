import RedirectToLibrary from '@/components/RedirectToLibrary';

// AudioRead has no Readest account: /auth and its sub-pages (sign-in, OAuth
// callback, password recovery) are never shown and redirect to the library.
export default function AuthLayout(_props: { children: React.ReactNode }) {
  return <RedirectToLibrary />;
}
