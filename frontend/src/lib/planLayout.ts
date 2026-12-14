/**
 * Tidy top-down tree layout for execution plans. Pure and framework-free so it can be unit tested
 * without a browser. Parents are centred over their children; siblings never overlap.
 */

export interface LayoutInput {
  id: string;
  children: LayoutInput[];
}

export interface LayoutOptions {
  nodeWidth: number;
  nodeHeight: number;
  horizontalGap: number;
  verticalGap: number;
}

export const DEFAULT_LAYOUT: LayoutOptions = {
  nodeWidth: 240,
  nodeHeight: 104,
  horizontalGap: 32,
  verticalGap: 56,
};

/** Top-left position of every node. */
export type Positions = Map<string, { x: number; y: number }>;

export function layoutTree(root: LayoutInput, options: LayoutOptions = DEFAULT_LAYOUT): Positions {
  const widths = new Map<string, number>();
  measure(root, options, widths);
  const positions: Positions = new Map();
  place(root, 0, 0, options, widths, positions);
  return positions;
}

/** Width of the band each subtree needs. */
function measure(node: LayoutInput, o: LayoutOptions, widths: Map<string, number>): number {
  const childrenWidth = node.children.reduce(
    (sum, child, i) => sum + measure(child, o, widths) + (i > 0 ? o.horizontalGap : 0),
    0,
  );
  const width = Math.max(o.nodeWidth, childrenWidth);
  widths.set(node.id, width);
  return width;
}

function place(
  node: LayoutInput,
  left: number,
  depth: number,
  o: LayoutOptions,
  widths: Map<string, number>,
  out: Positions,
) {
  const band = widths.get(node.id) ?? o.nodeWidth;
  const childrenWidth = node.children.reduce(
    (sum, child, i) => sum + (widths.get(child.id) ?? o.nodeWidth) + (i > 0 ? o.horizontalGap : 0),
    0,
  );
  out.set(node.id, { x: left + band / 2 - o.nodeWidth / 2, y: depth * (o.nodeHeight + o.verticalGap) });

  // Centre the children's band under this node's band.
  let childLeft = left + (band - childrenWidth) / 2;
  for (const child of node.children) {
    place(child, childLeft, depth + 1, o, widths, out);
    childLeft += (widths.get(child.id) ?? o.nodeWidth) + o.horizontalGap;
  }
}
