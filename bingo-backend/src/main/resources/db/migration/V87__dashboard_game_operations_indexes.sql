-- The dashboard counts today's closed/cancelled sessions by state and ended_at.
create index idx_bingo_sessions_state_ended_at on bingo_sessions (state, ended_at);

-- Today's gross ticket count filters purchased_at without a session_id predicate.
create index idx_bingo_tickets_purchased_at on bingo_tickets (purchased_at);
