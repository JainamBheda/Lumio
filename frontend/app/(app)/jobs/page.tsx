import type { Metadata } from "next";
import { JobBrowser } from "@/components/jobs/job-browser";
export const metadata: Metadata = { title: "Jobs" };
export default function JobsPage(){return <JobBrowser/>;}
