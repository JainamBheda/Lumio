# Application answers and the form helper

Application forms ask for the same things every time: phone number, links, notice period, expected pay. Candidates keep
their answers in Pentalamp once and reuse them.

## Saved answers

Settings, Application answers. Code: `profile/api/ApplicationAnswersService`, tables `application_answers` (the usual
questions, one row per account) and `saved_answers` (any other question, at most 100).

- Every field is optional. The candidate types each answer, or keeps one from a form by ticking it; nothing is inferred.
- What the confirmed CV says (phone, links) is offered next to an empty field with "from your CV". It is not copied until
  the candidate saves it.
- One answer per question. Two forms asking the same thing differ in case, punctuation and "required" marks, so answers are
  found by `FormQuestion.key`. "Why do you want to work at Acme?" and the same question about another employer are two
  questions.
- Refused, with a reason: questions about gender, caste, religion, marital status, disability, health, age, criminal
  records, identity documents and consent (`FormQuestion.isPrivate`). The candidate answers those on the form.
- "Countries you can work in without sponsorship" is a list the candidate writes. A country that isn't on it is an unknown,
  not a "no".
- Answers are private to the account, included in the data export, and deleted with the account. Phone numbers, pay and
  notice periods have `PiiRedactor` rules, and no log line includes an answer.

API: `GET` and `PUT /api/v1/application-answers`, `POST /api/v1/application-answers/saved` (the same question replaces its
answer), `DELETE /api/v1/application-answers/saved/{id}`.
