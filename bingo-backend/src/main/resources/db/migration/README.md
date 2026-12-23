# Flyway migration locations

The `common` location contains the shared migration history through V115.
The historical databases then diverged:

- `test` preserves the payment gateway migrations V116–V140 and the bingo
  claim migrations V141–V142 already used by the test database.
- `production` preserves the release branch's bingo claim migrations at
  V116–V117, then applies the payment gateway migrations at V118–V142.

Both deployment locations reach the same schema at V142. The deployment
script selects the matching location for each database. Do not combine these
directories or renumber an applied migration. New migrations from V143 onward
belong in `common` so both environments share one sequence again.
