-- Answers application forms ask for again and again, saved by the candidate to reuse. They are typed by the candidate, or
-- kept from a form only when the candidate says so; nothing here is inferred. See docs/autofill.md.
CREATE TABLE application_answers (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    phone varchar(24),
    linkedin_url varchar(300),
    github_url varchar(300),
    portfolio_url varchar(300),
    notice_period varchar(80),
    expected_pay varchar(80),
    current_pay varchar(80),
    -- Countries the candidate says they may work in without an employer's sponsorship.
    work_countries text[] NOT NULL DEFAULT '{}' CHECK (cardinality(work_countries) <= 10),
    willing_to_relocate boolean,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Other questions and the candidate's own answers. question_key is the question in lower case without punctuation, so the
-- same question on another form finds the answer.
CREATE TABLE saved_answers (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    question varchar(300) NOT NULL CHECK (question <> ''),
    question_key varchar(300) NOT NULL CHECK (question_key <> ''),
    answer varchar(3000) NOT NULL CHECK (answer <> ''),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT saved_answers_one_per_question UNIQUE (user_id, question_key)
);
