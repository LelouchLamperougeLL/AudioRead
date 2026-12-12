// Synthetic fixtures for the stalign tests. No real book text.

export const zipOf = async (entries: [name: string, text: string][]): Promise<Uint8Array> => {
  const { Uint8ArrayReader, Uint8ArrayWriter, ZipWriter } = await import('@zip.js/zip.js');
  const writer = new ZipWriter(new Uint8ArrayWriter(), { useWebWorkers: false });
  for (const [name, text] of entries) {
    await writer.add(name, new Uint8ArrayReader(new TextEncoder().encode(text)));
  }
  return writer.close();
};

export const XHTML_HEAD =
  '<?xml version="1.0" encoding="utf-8"?>\n' +
  '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">' +
  '<head><title>T</title><style>p { color: red; }</style></head>';

export const sentence = (id: string, inner: string) =>
  `<span id="${id}" epub:type="storyteller:sentence-span">${inner}</span>`;

export const xhtml = (body: string) => `${XHTML_HEAD}<body>${body}</body></html>`;

export const parseXhtml = (text: string): Document =>
  new DOMParser().parseFromString(text, 'application/xhtml+xml');
