-- Interactive, DBA-reviewed local QA grant remediation worksheet.
-- Target: only the dedicated QA accounts listed below on verified local MySQL.
-- This file performs read-only inspection. Mutations are commented templates
-- and require separate explicit DBA approval before one-at-a-time execution.
-- Never change @@GLOBAL.partial_revokes, account passwords, roles, or other accounts.

-- In an interactive mysql client, verify the server and wildcard semantics.
SELECT @@hostname AS mysql_hostname,
       @@port AS mysql_port,
       CURRENT_USER() AS dba_account,
       @@GLOBAL.partial_revokes AS partial_revokes;

-- Must return only the exact QA identities/hosts that actually exist.
SELECT User, Host, account_locked
FROM mysql.user
WHERE User IN (
    'bingo_qa_test_runner',
    'bingo_qa_functional_ro',
    'bingo_qa_maven_ro'
)
  AND Host IN ('127.0.0.1', 'localhost')
ORDER BY User, Host;

-- Run the generated SHOW GRANTS statement only for each returned exact account.
-- Review every row. Escaped underscores (for example `bingo\_qa\_test`) name
-- a literal schema. With partial_revokes=0, unescaped underscores are wildcards.
SELECT CONCAT(
           'SHOW GRANTS FOR ',
           QUOTE(User),
           '@',
           QUOTE(Host),
           ';'
       ) AS read_only_review_command
FROM mysql.user
WHERE User IN (
    'bingo_qa_test_runner',
    'bingo_qa_functional_ro',
    'bingo_qa_maven_ro'
)
  AND Host IN ('127.0.0.1', 'localhost')
ORDER BY User, Host;

-- Stop if partial_revokes is not 0, an unexpected account/host exists, or any
-- account has global grants, role grants, GRANT OPTION, or a broader pattern
-- (including bingo_qa_%). Do not use these templates for such cases.
--
-- Only after the observed SHOW GRANTS row and exact account host have been
-- independently reviewed and the DBA approves correction of that exact
-- unescaped target pattern, execute the matching REVOKE, then the escaped
-- GRANT, separately. These statements do not create accounts or reset passwords.
--
-- Example: functional application account on 127.0.0.1.
-- REVOKE ALL PRIVILEGES, GRANT OPTION ON `bingo_qa_test`.*
--     FROM 'bingo_qa_test_runner'@'127.0.0.1';
-- GRANT ALL PRIVILEGES ON `bingo\_qa\_test`.*
--     TO 'bingo_qa_test_runner'@'127.0.0.1';
--
-- Example: functional read-only verifier.
-- REVOKE ALL PRIVILEGES, GRANT OPTION ON `bingo_qa_test`.*
--     FROM 'bingo_qa_functional_ro'@'127.0.0.1';
-- GRANT SELECT ON `bingo\_qa\_test`.*
--     TO 'bingo_qa_functional_ro'@'127.0.0.1';
--
-- Example: Maven read-only verifier.
-- REVOKE ALL PRIVILEGES, GRANT OPTION ON `bingo_qa_maven_test`.*
--     FROM 'bingo_qa_maven_ro'@'127.0.0.1';
-- GRANT SELECT ON `bingo\_qa\_maven\_test`.*
--     TO 'bingo_qa_maven_ro'@'127.0.0.1';
--
-- If the runner's verified host is localhost, use that exact existing host in
-- both statements; do not create or rename an account. Never apply a template
-- unless its REVOKE scope exactly matches the observed bad grant.
--
-- After any approved correction, verify each account again:
-- SHOW GRANTS FOR 'bingo_qa_test_runner'@'127.0.0.1';
-- SHOW GRANTS FOR 'bingo_qa_functional_ro'@'127.0.0.1';
-- SHOW GRANTS FOR 'bingo_qa_maven_ro'@'127.0.0.1';
