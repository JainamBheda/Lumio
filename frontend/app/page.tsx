import { site } from "@/lib/site";

export default function Home() {
  return (
    <main className="mx-auto flex w-full max-w-3xl flex-1 flex-col justify-center gap-6 px-6 py-16">
      <p className="text-sm font-medium text-zinc-500">Foundation</p>
      <h1 className="text-4xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50">
        {site.name}
      </h1>
      <p className="max-w-2xl text-lg leading-8 text-zinc-600 dark:text-zinc-400">
        {site.description}
      </p>
      <section className="rounded-lg border border-zinc-200 p-6 dark:border-zinc-800">
        <h2 className="text-base font-medium text-zinc-950 dark:text-zinc-50">
          Nothing to show yet
        </h2>
        <p className="mt-2 text-zinc-600 dark:text-zinc-400">{site.emptyState}</p>
      </section>
    </main>
  );
}
