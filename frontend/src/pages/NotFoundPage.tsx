import { Link } from "react-router";

export default function NotFoundPage() {
  return (
    <main className="flex min-h-screen flex-col items-center justify-center gap-4 bg-navy-950 p-6 text-center">
      <p className="text-gradient text-5xl font-semibold">404</p>
      <h1 className="text-lg text-white">Page not found</h1>
      <Link to="/" className="btn-secondary">Back to home</Link>
    </main>
  );
}
