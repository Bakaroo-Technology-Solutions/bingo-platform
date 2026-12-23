UPDATE prize_settlement_policy
SET reason = 'Initial migration state: paused pending Admin review'
WHERE id = 1
  AND reason = 'Initial migration state: paused pending environment verification';
