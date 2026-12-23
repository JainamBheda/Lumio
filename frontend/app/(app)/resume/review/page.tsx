import { redirect } from "next/navigation";

/** Checking and correcting the details is part of the resume page now; old links and bookmarks land there. */
export default function ResumeReviewPage() {
  redirect("/resume");
}
