import { useParams } from "react-router";
import { Network } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";

export default function PlanDetailsPage() {
  const { analysisId } = useParams();
  return (
    <>
      <PageHeader title="Execution Plan Details" description={`Analysis ${analysisId ?? ""}`} />
      <Placeholder
        className="min-h-96"
        icon={Network}
        title="Full-screen plan explorer"
        description="Navigate large plans node by node with full estimated, actual and buffer metrics for each operation."
        milestone="PR 4 · Visualization"
      />
    </>
  );
}
