# Flyway migration locations

The `common` location contains the shared migration history through V115.
The historical databases then diverged:

- `test` preserves the payment gateway migrations V116–V140 and the bingo
  claim migrations V141–V142 used by the integration test sequence.
- `production` preserves the release branch's bingo claim migrations at
  V116–V117, then applies the payment gateway migrations at V118–V142.

Both hosted AWS databases and the local `dev` profile use the release branch's
V116–V117 history, so they use the `production` location. Integration tests use
the `test` location. Both sequences reach the same schema at V142. Do not
combine these directories or renumber an applied migration. New migrations
from V143 onward belong in `common` so all environments share one sequence
again.
