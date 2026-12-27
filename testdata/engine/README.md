One row = one answer of the speech engine: `at` = when it came, then `words`, or `finished`, or `failed` with `retry`; all times in milliseconds from the start of the talk.
A word has `text`, `from`, `to`, `mark` (speaker), `lang`, `kind` (left out = `ORIGINAL`, else `TRANSLATION` or `AS_IS`) and `final` (left out = still a guess, sent again in each row until it is final).
