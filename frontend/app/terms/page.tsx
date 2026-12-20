import type { Metadata } from "next";
import Link from "next/link";

import { LegalContact, LegalList, LegalPage, type LegalSection } from "@/components/legal/legal-page";
import { legal } from "@/lib/legal";

export const metadata: Metadata = {
  title: "Terms of Service",
  description: "The rules for using Pentalamp: your account, the emails you send, job listings, credits and what we are responsible for.",
};

const sections: LegalSection[] = [
  {
    id: "account",
    title: "Your account",
    body: (
      <LegalList>
        <li>You must be 18 or older.</li>
        <li>Give accurate details, use your own identity, and keep your password to yourself.</li>
        <li>You are responsible for what happens in your account. Tell us if you think someone else is using it.</li>
      </LegalList>
    ),
  },
  {
    id: "early",
    title: "An early version",
    body: <p>Pentalamp is still being tested. Features may change, stop working or be removed, and data could be lost. Keep your own copy of your CV and anything else you need.</p>,
  },
  {
    id: "listings",
    title: "Job listings and matches",
    body: (
      <>
        <p>Listings come from employers&apos; career pages, job feeds we are allowed to use, and links that users add for themselves. We show where each one came from, but we don&apos;t write them and can&apos;t promise that a job is still open, accurate or genuine. Check with the employer, and never pay anyone for a job.</p>
        <p>Match scores and eligibility checks are estimates. They are not hiring decisions, and we don&apos;t promise interviews or jobs.</p>
      </>
    ),
  },
  {
    id: "emails",
    title: "Emails you send",
    body: (
      <>
        <p>Pentalamp prepares drafts. Nothing is sent until you click Send, and emails go out from your own Gmail in your name. That makes you their sender, so:</p>
        <LegalList>
          <li>Read each email before you send it, and make sure everything in it is true. Drafts, including ones written with AI, can contain mistakes.</li>
          <li>Write only about jobs you really want, to people who hire for them.</li>
          <li>Don&apos;t send spam, harass anyone, or write again to someone who has asked you to stop.</li>
          <li>Follow the law and Gmail&apos;s own rules.</li>
        </LegalList>
        <p>We limit how many emails can be sent, add a link that lets the recipient stop further emails, and may hold back or refuse an email to protect recipients.</p>
      </>
    ),
  },
  {
    id: "content",
    title: "Your content",
    body: <p>Your CV, answers and emails stay yours. You allow us to store and process them only to provide Pentalamp to you, as described in the <Link href="/privacy" className="link-brand">Privacy Policy</Link>. Upload only what you have the right to share.</p>,
  },
  {
    id: "rules",
    title: "What isn't allowed",
    body: (
      <LegalList>
        <li>Pretending to be someone else, or giving false qualifications.</li>
        <li>Collecting listings, addresses or other people&apos;s data from Pentalamp with scripts or bots.</li>
        <li>Trying to get around limits or security, or into other people&apos;s accounts.</li>
        <li>Uploading harmful files or using Pentalamp for anything illegal.</li>
      </LegalList>
    ),
  },
  {
    id: "credits",
    title: "Price and credits",
    body: <p>Pentalamp is free at the moment. Some actions use credits, which limit how much each account can do. Credits have no cash value and can&apos;t be sold or transferred. If we introduce paid plans, we will show the price first, and you will pay only if you choose one.</p>,
  },
  {
    id: "ending",
    title: "Ending your account",
    body: <p>You can delete your account in Settings at any time. We may limit or close an account that breaks these terms or puts other people at risk, and we will tell you why unless the law or someone&apos;s safety prevents it.</p>,
  },
  {
    id: "responsibility",
    title: "What we are responsible for",
    body: (
      <>
        <p>We provide Pentalamp as it is and can&apos;t promise it will always be available or free of errors. As far as the law allows, we are not responsible for employers&apos; decisions, the content of listings or other websites, emails you choose to send, or losses we could not reasonably have foreseen.</p>
        <p>Nothing here limits a responsibility or a right that the law doesn&apos;t allow us to limit.</p>
      </>
    ),
  },
  {
    id: "changes",
    title: "Changes to these terms",
    body: <p>If we change these terms, we will update the date at the top and tell you about important changes before they apply. If you don&apos;t agree with a change, you can stop using Pentalamp and delete your account.</p>,
  },
  {
    id: "law",
    title: "Law",
    body: <p>These terms follow the laws of India, and Indian courts decide any dispute we can&apos;t settle by talking.</p>,
  },
  {
    id: "contact",
    title: "Contact us",
    body: <LegalContact />,
  },
];

export default function TermsPage() {
  return (
    <LegalPage
      title="Terms of Service"
      intro={
        <>
          <p>These terms are an agreement between you and {legal.name} (&ldquo;we&rdquo;, &ldquo;us&rdquo;), which runs Pentalamp. By using Pentalamp, you accept them.</p>
          <p>In short: be honest, check every email before you send it, and don&apos;t misuse other people&apos;s data.</p>
        </>
      }
      sections={sections}
    />
  );
}
