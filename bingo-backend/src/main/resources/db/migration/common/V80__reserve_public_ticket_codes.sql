create table bingo_ticket_code_reservations (
    public_ticket_code varchar(24) not null primary key
) engine=InnoDB;

insert into bingo_ticket_code_reservations (public_ticket_code)
select public_ticket_code
from bingo_tickets;
