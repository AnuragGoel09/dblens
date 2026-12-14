import { GitCompare } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";

export default function ComparePage() {
  return (
    <>
      <PageHeader
        title="Compare Plans"
        description="Compare a plan before and after an optimization to see improvements and regressions."
      />
      <Placeholder
        className="min-h-80"
        icon={GitCompare}
        title="Before / after comparison"
        description="Execution and planning time, buffers, rows, scan and join strategies, and structural differences side by side. Costs from different environments are flagged as not directly comparable."
        milestone="PR 6 · Plan comparison"
      />
    </>
  );
}
