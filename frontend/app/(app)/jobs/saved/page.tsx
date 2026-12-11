import { redirect } from "next/navigation";

/** Saved jobs moved to a tab of Apply Jobs; old links and bookmarks land there. */
export default function SavedJobsPage() {
  redirect("/jobs?tab=saved");
}
