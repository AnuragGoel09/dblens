import { screen } from "@testing-library/react";
import { mockFetchJson, renderApp } from "./test/renderApp";

const HEALTHY = { status: "UP", version: "0.1.0", database: { status: "UP" } };

describe("Landing page", () => {
  it("communicates the core promises", () => {
    renderApp("/");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(/understand your database/i);
    expect(screen.getByText(/free and open source/i)).toBeInTheDocument();
    expect(screen.getByText(/no sign-up required/i)).toBeInTheDocument();
    expect(screen.getByText(/no database connection needed/i)).toBeInTheDocument();
    expect(screen.getByText(/works with pasted explain json/i)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /analyze a plan/i })).toHaveAttribute("href", "/app/analyze");
    expect(screen.getByRole("heading", { name: /ai that shows its work/i })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Ask the plan" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /before \/ after comparison/i })).toBeInTheDocument();
    expect(screen.queryByText(/coming soon/i)).not.toBeInTheDocument();
  });
});

describe("App shell", () => {
  it("renders the sidebar navigation on app pages", () => {
    mockFetchJson(200, HEALTHY);
    renderApp("/app/analyze");
    const nav = screen.getByRole("navigation", { name: "Main" });
    for (const label of ["Home", "Query Analyzer", "Plan History", "Compare Plans", "Settings", "About"]) {
      expect(nav).toHaveTextContent(label);
    }
  });

  it("shows backend online when the health check succeeds", async () => {
    mockFetchJson(200, HEALTHY);
    renderApp("/app/analyze");
    expect(await screen.findByText(/backend online · v0.1.0/i)).toBeInTheDocument();
  });

  it("shows degraded status when the API reports the database down (503)", async () => {
    mockFetchJson(503, { status: "DOWN", version: "0.1.0", database: { status: "DOWN" } });
    renderApp("/app/analyze");
    expect(await screen.findByText(/database down/i)).toBeInTheDocument();
  });

  it("shows a not-found page for unknown routes", () => {
    renderApp("/nope");
    expect(screen.getByText(/page not found/i)).toBeInTheDocument();
  });
});
