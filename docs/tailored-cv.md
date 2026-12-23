# CV for one job

On a job's page, "CV for this job" orders the candidate's confirmed CV for that listing and prints it as a PDF or Word
file. Code: `resume/api/TailoredCvService`, `resume/domain/CvTailor`, `CvPdfWriter` and `CvDocxWriter`.

What it does:

- Skills the listing asks for come first, in the listing's order.
- A technology confirmed under a job or project but missing from the skills list is added to it, and the candidate is told.
- In each job and project, points that name an asked skill come first.
- The project that uses most of the asked skills comes first.

What it never does:

- Write, reword or leave out anything. Every word comes from details the candidate confirmed (`TailoredCvTest` checks that
  the words are the same with and without a listing). No AI is used.
- Claim a skill. What the listing asks for and the CV doesn't mention is listed beside the preview, not in the CV.
- Reorder jobs or education, which would look like hiding something.
- Change or store anything. The file is built when asked for; the uploaded CV stays as it is.

The layout is one column of real text in plain wording, because many employers read CVs with a parser first. The tests read
both files back with Lumio's own CV parser and expect the same jobs, projects and skills.

The PDF font (Liberation Sans, bundled with PDFBox, SIL Open Font License) has Latin, Greek and Cyrillic letters. The rupee
sign is printed as "Rs" and emoji are left out. A CV with other letters, such as Devanagari, is refused as a PDF with advice
to use the Word file, which can show them.

API: `GET /api/v1/resume/me/tailored?jobId=` (preview with `changes` and `missing`; `cv` is null until details are confirmed)
and `GET /api/v1/resume/me/tailored/file?jobId=&format=PDF|DOCX`. Both need the session and a listing the candidate may see.

## The whole CV in a design

The resume page prints the same confirmed facts for no listing in particular, in the candidate's own order:
`GET /api/v1/resume/me/designed/file?format=PDF|DOCX&layout=CLASSIC|CENTERED|COMPACT&accent=BLACK|BLUE|GREEN|MAROON`. `CvLook` holds
the designs. A design changes spacing, alignment and one color, never a word; `TailoredCvTest.everyDesignSaysTheSame` checks
that. The choice is kept in the browser only. A CV for one listing always uses the plain look.

The browser extension offers the CV for one job next to the uploaded one when it knows the listing ([autofill.md](autofill.md)); the
uploaded one is the default. Application emails still attach the uploaded CV.
