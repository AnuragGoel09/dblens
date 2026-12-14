import { History } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";

export default function HistoryPage() {
  return (
    <>
      <PageHeader
        title="Plan History"
        description="Your past analyses. History is stored only in this browser and never uploaded."
      />
      <Placeholder
        className="min-h-80"
        icon={History}
        title="No analyses yet"
        description="Analyses you run will appear here so you can reopen, export or delete them."
      />
    </>
  );
}
