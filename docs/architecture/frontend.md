# Frontend shell

The frontend is a Next.js 16 App Router application using TypeScript, Tailwind
CSS 4, and shadcn/ui primitives. It currently provides the responsive shell
only; no product data is loaded.

## Routes

| Route | Purpose |
| --- | --- |
| `/` | Responsive marketing page |
| `/dashboard` | Workspace overview placeholder |
| `/jobs` | Planned role table and module boundaries |
| `/resume` | Private resume workspace placeholder |
| `/applications` | Planned application workflow placeholder |
| `/outreach` | Draft-only outreach placeholder |
| `/settings` | Form, button, and toast pattern preview |

The workspace routes live in `frontend/app/(app)`. The route group shares one
sidebar/topbar layout and does not add a URL segment.

## Design system

- Typography: Geist Sans for body/headings, Geist Mono for code. Fonts are
  mapped through `--font-sans`, `--font-heading`, and `--font-mono`.
- Spacing: `--page-gutter`, `--content-width`, `--section-space`, and
  `--sidebar-width` drive the shared `layout-container` utility and app shell.
- Colors: shadcn/ui CSS-variable tokens are extended with `--brand`,
  `--success`, `--warning`, and `--info`; dark mode uses the same token names.
- Controls: buttons, inputs, labels, textareas, selects, switches, checkboxes,
  cards, tables, badges, and toasts come from `components/ui`.
- States: `components/common` provides page headers, development notices,
  empty tables, loading skeletons, error panels, retry buttons, and not-found
  panels.

## Placeholder policy

Every placeholder is labeled as a development preview. The shell does not
contain jobs, employers, contacts, resumes, emails, salaries, achievements,
application records, or outreach messages. Settings controls demonstrate UI
patterns only; the theme control is local and no preference is persisted.

## Verification

From `frontend/`:

```bash
npm test
npm run lint
npx tsc --noEmit
npm run build
```
