import { Navigate, Route, Routes } from "react-router";
import AppLayout from "./components/AppLayout";
import LandingPage from "./pages/LandingPage";
import AnalyzerPage from "./pages/AnalyzerPage";
import PlanDetailsPage from "./pages/PlanDetailsPage";
import ComparePage from "./pages/ComparePage";
import HistoryPage from "./pages/HistoryPage";
import SettingsPage from "./pages/SettingsPage";
import DocsPage from "./pages/DocsPage";
import NotFoundPage from "./pages/NotFoundPage";
import PageViews from "./components/PageViews";

export default function App() {
  return (
    <>
    <PageViews />
    <Routes>
      <Route path="/" element={<LandingPage />} />
      <Route element={<AppLayout />}>
        <Route path="/app" element={<Navigate to="/app/analyze" replace />} />
        <Route path="/app/analyze" element={<AnalyzerPage />} />
        <Route path="/app/plans/:analysisId" element={<PlanDetailsPage />} />
        <Route path="/app/compare" element={<ComparePage />} />
        <Route path="/app/history" element={<HistoryPage />} />
        <Route path="/app/settings" element={<SettingsPage />} />
        <Route path="/docs" element={<DocsPage />} />
      </Route>
      <Route path="*" element={<NotFoundPage />} />
    </Routes>
    </>
  );
}
