import type { ResumeMetadata } from "./resume-api";

export type ResumeManagerState = {
  loading: boolean;
  resume: ResumeMetadata | null;
  progress: number;
  uploading: boolean;
  deleting: boolean;
  confirmDelete: boolean;
  error: string | null;
};

export const INITIAL_RESUME_MANAGER_STATE: ResumeManagerState = {
  loading: true,
  resume: null,
  progress: 0,
  uploading: false,
  deleting: false,
  confirmDelete: false,
  error: null,
};

export type ResumeManagerAction =
  | { type: "loaded"; resume: ResumeMetadata | null }
  | { type: "load-failed"; error: string }
  | { type: "upload-started" }
  | { type: "upload-progress"; progress: number }
  | { type: "upload-complete"; resume: ResumeMetadata }
  | { type: "upload-failed"; error: string }
  | { type: "delete-prompt"; open: boolean }
  | { type: "delete-started" }
  | { type: "delete-complete" }
  | { type: "delete-failed"; error: string }
  | { type: "clear-error" };

export function resumeManagerReducer(
  state: ResumeManagerState,
  action: ResumeManagerAction,
): ResumeManagerState {
  switch (action.type) {
    case "loaded":
      return { ...state, loading: false, resume: action.resume, error: null };
    case "load-failed":
      return { ...state, loading: false, error: action.error };
    case "upload-started":
      return { ...state, uploading: true, progress: 0, error: null };
    case "upload-progress":
      return { ...state, progress: Math.max(0, Math.min(100, action.progress)) };
    case "upload-complete":
      return { ...state, uploading: false, progress: 100, resume: action.resume, error: null };
    case "upload-failed":
      return { ...state, uploading: false, progress: 0, error: action.error };
    case "delete-prompt":
      return { ...state, confirmDelete: action.open, error: null };
    case "delete-started":
      return { ...state, deleting: true, error: null };
    case "delete-complete":
      return { ...state, deleting: false, resume: null, confirmDelete: false, error: null };
    case "delete-failed":
      return { ...state, deleting: false, error: action.error };
    case "clear-error":
      return { ...state, error: null };
  }
}
