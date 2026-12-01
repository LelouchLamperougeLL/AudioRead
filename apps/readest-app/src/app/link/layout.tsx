import RedirectToLibrary from '@/components/RedirectToLibrary';

// Device linking signs a device in to a Readest account, which AudioRead does
// not have: /link redirects to the library.
export default function LinkLayout(_props: { children: React.ReactNode }) {
  return <RedirectToLibrary />;
}
