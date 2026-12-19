-- A notification is a durable snapshot. Removing its source announcement or outbox event
-- must not cascade into the Player's notification history.
alter table notifications drop foreign key fk_notifications_announcement;
alter table notifications drop foreign key fk_notifications_event;
alter table notifications
    add constraint fk_notifications_event foreign key (event_id)
        references notification_events(id) on delete set null;
