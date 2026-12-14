import { KeyRound } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";

export default function SettingsPage() {
  return (
    <>
      <PageHeader title="Settings" description="Configure optional AI providers. Core analysis never needs an API key." />
      <Placeholder
        className="min-h-80"
        icon={KeyRound}
        title="AI provider settings"
        description="Choose an OpenAI-compatible, Gemini or local Ollama provider. Keys stay in this browser session and are never stored on the server."
        milestone="PR 5 · AI explanation"
      />
    </>
  );
}
