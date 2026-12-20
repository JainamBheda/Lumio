import type { Metadata } from "next";
import Link from "next/link";

import { LegalContact, LegalList, LegalPage, type LegalSection } from "@/components/legal/legal-page";
import { legal } from "@/lib/legal";

export const metadata: Metadata = {
  title: "Privacy Policy",
  description: "What Pentalamp collects, why, who else handles it, how it uses your Google account, and how to export or delete your data.",
};

const external = { target: "_blank", rel: "noopener noreferrer", className: "link-brand" } as const;

// Every statement here describes what the code does. Change this page with the feature, and the date in lib/legal.ts.
const sections: LegalSection[] = [
  {
    id: "collect",
    title: "What we collect",
    body: (
      <>
        <p>Most of it is what you type or upload:</p>
        <LegalList>
          <li><strong>Account:</strong> your email address, and your password as a one-way hash that we can&apos;t turn back into the password.</li>
          <li><strong>Profile and CV:</strong> your name, education, location, target roles and preferences, the CV file you upload, the text read from it, and the details you confirm.</li>
          <li><strong>Application answers:</strong> answers you choose to save for job forms, such as your phone number, profile links, notice period or pay. We refuse to store answers about health, identity documents and other sensitive questions.</li>
          <li><strong>Your job search:</strong> jobs you save, hide, add or report, your matches, applications, notes and reminders, and the job alerts you turn on.</li>
          <li><strong>Emails you prepare:</strong> drafts, the address each one goes to, and when it was sent.</li>
          <li><strong>Credits and feedback:</strong> your credit balance and history, and ratings or comments you send us.</li>
        </LegalList>
        <p>We also record a few events, such as &ldquo;CV read&rdquo; or &ldquo;job saved&rdquo;, with your account and the time but without any content. Our servers and hosting providers see your IP address, which we use to limit repeated sign-in attempts.</p>
        <p>Pentalamp has no advertising and no third-party analytics.</p>
      </>
    ),
  },
  {
    id: "use",
    title: "How we use it",
    body: (
      <>
        <LegalList>
          <li>To run your account and keep it secure.</li>
          <li>To find jobs that fit the CV details you confirmed, and to explain why they fit.</li>
          <li>To write drafts for you, and to send the emails you approve.</li>
          <li>To send password resets, and job alerts if you turn them on.</li>
          <li>To see which features work and fix what doesn&apos;t.</li>
        </LegalList>
        <p>We don&apos;t sell your data, show it to employers, or use it for advertising. An employer sees only what you send them.</p>
      </>
    ),
  },
  {
    id: "google",
    title: "Your Google account and Gmail",
    body: (
      <>
        <p><strong>Signing in with Google</strong> gives us your email address, your basic profile and an identifier for your Google account. We keep the email address and the identifier, to recognise you next time.</p>
        <p><strong>Connecting Gmail</strong> is separate and optional. We ask for one Gmail permission, &ldquo;Send email on your behalf&rdquo; (<code className="text-sm break-all">gmail.send</code>), along with the address of the account you connect.</p>
        <LegalList>
          <li><strong>What we do with it:</strong> send the emails you choose, only after you click Send, with your CV attached unless you turn that off.</li>
          <li><strong>What we can&apos;t do:</strong> read, search, change or delete your mail. The permission doesn&apos;t allow it.</li>
          <li><strong>What we store:</strong> the connected address, the access keys Google gives us (encrypted), and Google&apos;s reference numbers for emails sent through Pentalamp, so that a follow-up joins the same conversation.</li>
          <li><strong>Who gets it:</strong> nobody apart from the hosting providers listed below, who store it for us. We don&apos;t sell it, use it for advertising, or use it to train AI models, and nobody at Pentalamp reads it unless you ask us to, the law requires it, or it is needed for security.</li>
          <li><strong>How to stop it:</strong> disconnect Gmail in Settings or delete your account. Either one deletes the keys and removes the permission at Google. You can also remove it in <a href="https://myaccount.google.com/connections" {...external}>your Google Account</a>.</li>
        </LegalList>
        <p>
          Pentalamp&apos;s use and transfer to any other app of information received from Google APIs will adhere to
          the <a href="https://developers.google.com/terms/api-services-user-data-policy" {...external}>Google API Services User Data Policy</a>, including the Limited Use requirements.
        </p>
      </>
    ),
  },
  {
    id: "linkedin",
    title: "Signing in with LinkedIn",
    body: <p>If you sign in with LinkedIn, it gives us your email address and an identifier for your LinkedIn account. We don&apos;t see your password, connections, messages or posts, and we never post for you.</p>,
  },
  {
    id: "ai",
    title: "When AI is used",
    body: (
      <>
        <p>Your CV is read by ordinary software on our servers, not by AI. If AI drafting is switched on, we ask before using it for a draft, and you can always use a template instead.</p>
        <p>If you agree, we send the AI provider (Groq or Google Gemini) your name and the education, experience, projects and skills you confirmed, with the job&apos;s title, employer and some or all of the listing&apos;s text. We don&apos;t send your CV file, your email address or phone number, the recipient&apos;s details, or anything from your Google account.</p>
      </>
    ),
  },
  {
    id: "share",
    title: "Who else handles your data",
    body: (
      <>
        <p>Only companies that help us run Pentalamp, and only for that:</p>
        <LegalList>
          <li><strong>Vercel</strong> delivers the website and passes your requests to our server.</li>
          <li><strong>Render</strong> hosts our server, database and CV files, in Singapore.</li>
          <li><strong>Google</strong> handles Google sign-in and sends the emails you approve from your Gmail. <strong>LinkedIn</strong> handles LinkedIn sign-in.</li>
          <li><strong>An email delivery provider</strong> sends password resets and job alerts.</li>
          <li><strong>Groq or Google Gemini</strong> writes drafts, only when you agree.</li>
        </LegalList>
        <p>This means your data is stored and handled outside India. We may also disclose data when the law requires it.</p>
      </>
    ),
  },
  {
    id: "keep",
    title: "How long we keep it",
    body: (
      <LegalList>
        <li>Your account data stays until you delete it or your account.</li>
        <li>Deleting your account removes your data from our live systems straight away, and your CV file shortly after. Copies in our hosting provider&apos;s backups disappear as those backups expire.</li>
        <li>Event records are deleted after 180 days.</li>
        <li>If someone asks to stop receiving emails, we keep a one-way fingerprint of their address for as long as needed to respect that, even if the account that wrote to them is deleted.</li>
      </LegalList>
    ),
  },
  {
    id: "rights",
    title: "Your choices and rights",
    body: (
      <>
        <LegalList>
          <li><strong>See and take your data:</strong> download all of it in Settings.</li>
          <li><strong>Correct it:</strong> edit your profile, CV details and saved answers at any time.</li>
          <li><strong>Delete it:</strong> delete your CV, saved answers or whole account in Settings.</li>
          <li><strong>Withdraw permission:</strong> disconnect Gmail, turn off job alerts, or stop using AI whenever you like.</li>
        </LegalList>
        <p>For anything you can&apos;t do yourself, or to make a complaint, contact us using the details below. If you are in India and our answer doesn&apos;t settle it, you can complain to the Data Protection Board of India.</p>
      </>
    ),
  },
  {
    id: "recruiters",
    title: "If you received an email from a candidate",
    body: (
      <>
        <p>Pentalamp users can write to hiring addresses that employers have published in a job listing or on their own website. We store the address, any name and role published with it, and where we found it. We never guess addresses. Candidates can also type in an address themselves.</p>
        <p>You can <Link href="/opt-out" className="link-brand">stop all email from Pentalamp users</Link> and have your address deleted, without an account.</p>
      </>
    ),
  },
  {
    id: "security",
    title: "Cookies and security",
    body: (
      <>
        <p>We use two necessary cookies: one keeps you signed in, and one protects forms from being submitted by other websites. Your browser also remembers whether you chose the light or dark theme. There are no advertising or tracking cookies.</p>
        <p>Connections are encrypted, Gmail access keys are encrypted again before we store them, and CV files are never public. No system is perfectly secure. If a breach affects you, we will tell you as the law requires.</p>
      </>
    ),
  },
  {
    id: "age",
    title: "Age",
    body: <p>Pentalamp is for people aged 18 and over. If you think someone younger has an account, tell us and we will delete it.</p>,
  },
  {
    id: "changes",
    title: "Changes to this policy",
    body: <p>If we change this policy, we will update the date at the top. If a change affects how we use data you have already given us, we will tell you before it applies.</p>,
  },
  {
    id: "contact",
    title: "Contact us",
    body: <LegalContact />,
  },
];

export default function PrivacyPage() {
  return (
    <LegalPage
      title="Privacy Policy"
      intro={
        <>
          <p>Pentalamp is run by {legal.name} (&ldquo;we&rdquo;, &ldquo;us&rdquo;). It helps students and new graduates find jobs, track applications and write to employers.</p>
          <p>In short: we collect what the service needs, we never sell it, we can&apos;t read your Gmail, nothing is sent without your click, and you can download or delete everything yourself.</p>
        </>
      }
      sections={sections}
    />
  );
}
