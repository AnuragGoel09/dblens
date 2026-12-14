/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Backend origin when it differs from the frontend's, e.g. https://dblens-api.onrender.com. */
  readonly VITE_API_BASE_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
