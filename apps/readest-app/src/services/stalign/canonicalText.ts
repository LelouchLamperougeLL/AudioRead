/**
 * A whitespace-normalized view of a DOM subtree's text, with a map from each
 * canonical char back to its source text node. Used to line up the marked
 * EPUB's sentences with the original EPUB the user reads.
 */

export interface CanonicalText {
  /** Text with whitespace runs collapsed to ' ' and the ends trimmed. */
  text: string;
  /** Source text node and offset of the canonical char at `index`. */
  at(index: number): { node: Text; offset: number };
  /**
   * The canonical [start, end) of a subtree's own text, trimmed of whitespace,
   * or null when it has no visible text. Linear in the subtree's size.
   */
  rangeOf(node: Node): [start: number, end: number] | null;
}

const WHITESPACE = /[\s\u00a0\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]/;
const SKIPPED = new Set(['script', 'style', 'noscript', 'template']);

const TEXT_NODE = 3;
const ELEMENT_NODE = 1;

const isSkipped = (node: Node) =>
  node.nodeType === ELEMENT_NODE && SKIPPED.has((node as Element).localName.toLowerCase());

/** Visits the text nodes under `root` in document order, skipping script-like contents. */
export function forEachTextNode(root: Node, visit: (node: Text) => void): void {
  if (root.nodeType === TEXT_NODE) {
    visit(root as Text);
    return;
  }
  if (isSkipped(root)) return;
  let node: Node | null = root.firstChild;
  while (node) {
    if (node.nodeType === TEXT_NODE) {
      visit(node as Text);
    } else if (node.firstChild && !isSkipped(node)) {
      node = node.firstChild;
      continue;
    }
    while (node && node !== root && !node.nextSibling) node = node.parentNode;
    if (!node || node === root) break;
    node = node.nextSibling;
  }
}

export function canonicalText(root: Node): CanonicalText {
  const chunks: string[] = [];
  const nodes: Text[] = [];
  // Per canonical char: index into `nodes` and offset in that node.
  let nodeOf = new Int32Array(1024);
  let offsetOf = new Int32Array(1024);
  let length = 0;
  // Per text node: canonical indices of its first and last visible chars.
  const visible = new Map<Text, [first: number, last: number]>();

  let started = false;
  let pendingNode = -1;
  let pendingOffset = 0;

  const push = (ch: string, nodeIndex: number, offset: number) => {
    if (length === nodeOf.length) {
      const grownNodes = new Int32Array(length * 2);
      const grownOffsets = new Int32Array(length * 2);
      grownNodes.set(nodeOf);
      grownOffsets.set(offsetOf);
      nodeOf = grownNodes;
      offsetOf = grownOffsets;
    }
    chunks.push(ch);
    nodeOf[length] = nodeIndex;
    offsetOf[length] = offset;
    length++;
  };

  forEachTextNode(root, (textNode) => {
    const data = textNode.data;
    if (!data) return;
    const nodeIndex = nodes.length;
    nodes.push(textNode);
    let first = -1;
    let last = -1;
    for (let i = 0; i < data.length; i++) {
      const ch = data[i]!;
      if (WHITESPACE.test(ch)) {
        if (started && pendingNode < 0) {
          pendingNode = nodeIndex;
          pendingOffset = i;
        }
        continue;
      }
      if (pendingNode >= 0) {
        push(' ', pendingNode, pendingOffset);
        pendingNode = -1;
      }
      if (first < 0) first = length;
      last = length;
      push(ch, nodeIndex, i);
      started = true;
    }
    if (first >= 0) visible.set(textNode, [first, last]);
  });

  const text = chunks.join('');

  return {
    text,
    at(index: number) {
      if (index < 0 || index >= length) {
        throw new RangeError(`canonical index ${index} out of range 0..${length - 1}`);
      }
      return { node: nodes[nodeOf[index]!]!, offset: offsetOf[index]! };
    },
    rangeOf(node: Node) {
      let start = -1;
      let end = -1;
      forEachTextNode(node, (t) => {
        const span = visible.get(t);
        if (!span) return;
        if (start < 0) start = span[0];
        end = span[1] + 1;
      });
      return start < 0 ? null : [start, end];
    },
  };
}
