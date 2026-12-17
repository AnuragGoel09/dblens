/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Backend origin when it differs from the frontend's, e.g. https://dblens-api.onrender.com. */
  readonly VITE_API_BASE_URL?: string;
  /** GoatCounter site code; when set, the build counts page views and usage events anonymously. */
  readonly VITE_GOATCOUNTER_CODE?: string;
  /** Plans analyzed before the landing page shows its public counter (default 500). */
  readonly VITE_USAGE_MIN_COUNT?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
