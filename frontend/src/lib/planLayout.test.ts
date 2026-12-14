import { DEFAULT_LAYOUT, layoutTree, type LayoutInput } from "./planLayout";

const n = (id: string, ...children: LayoutInput[]): LayoutInput => ({ id, children });
const { nodeWidth, nodeHeight, verticalGap, horizontalGap } = DEFAULT_LAYOUT;

describe("layoutTree", () => {
  it("places a single node at the origin", () => {
    expect(layoutTree(n("a")).get("a")).toEqual({ x: 0, y: 0 });
  });

  it("puts each depth on its own row", () => {
    const pos = layoutTree(n("a", n("b", n("c"))));
    expect(pos.get("a")?.y).toBe(0);
    expect(pos.get("b")?.y).toBe(nodeHeight + verticalGap);
    expect(pos.get("c")?.y).toBe(2 * (nodeHeight + verticalGap));
  });

  it("centres a parent over its children", () => {
    const pos = layoutTree(n("a", n("b"), n("c"), n("d")));
    const centre = (id: string) => (pos.get(id)?.x ?? NaN) + nodeWidth / 2;
    expect(centre("a")).toBeCloseTo((centre("b") + centre("d")) / 2);
  });

  it("never overlaps nodes on the same row, even with uneven subtrees", () => {
    const tree = n("r", n("a", n("a1"), n("a2"), n("a3")), n("b"), n("c", n("c1", n("c11"), n("c12"))));
    const pos = [...layoutTree(tree).entries()];
    for (const [idA, a] of pos) {
      for (const [idB, b] of pos) {
        if (idA !== idB && a.y === b.y) {
          expect(Math.abs(a.x - b.x)).toBeGreaterThanOrEqual(nodeWidth + horizontalGap - 0.001);
        }
      }
    }
  });
});
