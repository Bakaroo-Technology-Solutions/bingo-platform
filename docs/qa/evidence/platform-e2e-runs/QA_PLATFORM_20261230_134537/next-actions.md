# Scheduler Follow-up Actions

1. Keep the current `android-test` runtime with both global scheduling
   switches and all state-changing job flags disabled.
2. Only test a scheduled workflow later under a separate, explicit scenario
   authorization: exact parent run ID, exact single-job allowlist, verified
   loopback `bingo_qa_test` identity, financial posting disabled, and
   external delivery disabled. Capture before/after audit and state evidence.
3. Keep `MAVEN-DB-VERSION-001` separate. The Maven integration owner/DBA must
   follow the preservation procedure and obtain explicit approval before any
   schema action. The V18 schema remains unchanged.
4. Carry forward all non-scheduler blockers and their owner actions from
   [the prior blocker register](../QA_PLATFORM_20261230_123348/blocker-register.md).
   They were not retested or cleared here.
5. Do not treat this scheduler-isolation result as a full-platform GO. No
   comprehensive functional test inventory, financial posting, provider
   settlement or performance load was run in this task.
