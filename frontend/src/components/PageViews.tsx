import { useEffect } from "react";
import { useLocation } from "react-router";
import { countPageView } from "../lib/analytics";

/** Counts a page view on every route change (does nothing when analytics is off). */
export default function PageViews() {
  const { pathname } = useLocation();
  useEffect(() => {
    countPageView(pathname);
  }, [pathname]);
  return null;
}
