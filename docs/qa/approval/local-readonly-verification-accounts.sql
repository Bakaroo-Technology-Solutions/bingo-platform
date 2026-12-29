-- DBA review proposal only. Do not execute until the DBA confirms the local
-- MySQL instance, checks whether these exact accounts already exist, and
-- approves this change for the two named QA schemas.
--
-- Account discovery (read-only):
SELECT User, Host, account_locked
FROM mysql.user
WHERE User IN ('bingo_qa_functional_ro', 'bingo_qa_maven_ro')
ORDER BY User, Host;

-- If either account exists, inspect its exact grants and do not reset its
-- password or alter its grants as part of this proposal:
-- SHOW GRANTS FOR 'bingo_qa_functional_ro'@'127.0.0.1';
-- SHOW GRANTS FOR 'bingo_qa_maven_ro'@'127.0.0.1';

-- Execute the applicable CREATE/GRANT pair only for an absent account after
-- explicit approval. MySQL returns a generated password; transfer it directly
-- to the approved secret store and never include it in logs or source control.
-- CREATE USER 'bingo_qa_functional_ro'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD;
-- GRANT SELECT ON `bingo_qa_test`.* TO 'bingo_qa_functional_ro'@'127.0.0.1';

-- CREATE USER 'bingo_qa_maven_ro'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD;
-- GRANT SELECT ON `bingo_qa_maven_test`.* TO 'bingo_qa_maven_ro'@'127.0.0.1';

-- No role, global grant, GRANT OPTION, password persistence, or application
-- account reuse is intended. Verify CURRENT_ROLE() is NONE and SHOW GRANTS
-- contains only USAGE on *.* plus SELECT on that account's exact schema.
