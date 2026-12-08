/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** IANA zone of the hospital, for showing times. Defaults to Asia/Amman, as the API does. */
  readonly VITE_HOSPITAL_TIME_ZONE?: string;
  /** Demo builds only: the shared, public demo password, for one-click sign-in. */
  readonly VITE_DEMO_PASSWORD?: string;
}
