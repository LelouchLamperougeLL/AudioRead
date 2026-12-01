import RedirectToLibrary from '@/components/RedirectToLibrary';

// AudioRead has no Readest account, plans or cloud storage: /user and its
// sub-pages are never shown and redirect to the library.
export default function ProfileLayout(_props: { children: React.ReactNode }) {
  return <RedirectToLibrary />;
}
