import type { Finding, PlanNode, Severity } from "../api/plans";
import { worst } from "../components/SeverityBadge";

/** "Seq Scan on orders", "Index Scan using idx on orders", "Hash Join". */
export function describeNode(node: PlanNode): string {
  let s = node.nodeType;
  if (node.indexName) s += ` using ${node.indexName}`;
  if (node.relationName) s += ` on ${node.relationName}`;
  return s;
}

/** Every node in depth-first order. */
export function allNodes(root: PlanNode): PlanNode[] {
  return [root, ...root.children.flatMap(allNodes)];
}

/** The most severe finding per node id. */
export function severityByNode(findings: Finding[]): Record<string, Severity> {
  const byNode: Record<string, Severity[]> = {};
  for (const f of findings) {
    for (const id of f.nodeIds) (byNode[id] ??= []).push(f.severity);
  }
  return Object.fromEntries(
    Object.entries(byNode).flatMap(([id, list]) => {
      const w = worst(list);
      return w ? [[id, w]] : [];
    }),
  );
}
