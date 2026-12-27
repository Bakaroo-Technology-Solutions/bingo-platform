package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayReviewCaseResponse;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayExceptionReviewService {
    private final JdbcTemplate jdbc;

    public PaymentGatewayExceptionReviewService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayReviewCaseResponse> listOpenCases() {
        return jdbc.query("""
                select case_type, case_id, payment_event_id, deposit_claim_id, reason_code, status,
                       normalized_reference, event_amount, contested_amount, currency,
                       receiving_bank_account_id, opened_at
                from (
                    select 'PAYMENT_EVENT' as case_type, x.id as case_id, x.payment_event_id,
                           x.deposit_claim_id, x.exception_code as reason_code, x.status,
                           e.normalized_transaction_reference as normalized_reference,
                           e.amount as event_amount, d.submitted_cash_amount as contested_amount,
                           e.currency, e.receiving_bank_account_id, x.created_at as opened_at
                    from payment_gateway_exceptions x
                    join payment_gateway_events e on e.id=x.payment_event_id
                    left join deposit_claims d on d.id=x.deposit_claim_id
                    where x.status='OPEN'
                    union all
                    select 'COMPETING_DEPOSIT' as case_type, c.id as case_id, null as payment_event_id,
                           c.existing_deposit_claim_id as deposit_claim_id,
                           'COMPETING_CLAIM' as reason_code, c.status,
                           c.normalized_transaction_reference as normalized_reference,
                           null as event_amount, c.contested_amount, c.currency,
                           c.receiving_bank_account_id, c.created_at as opened_at
                    from deposit_payment_claim_conflicts c
                    where c.status='OPEN'
                ) review_cases
                order by opened_at, case_type, case_id
                limit 200
                """, (result, row) -> new PaymentGatewayReviewCaseResponse(
                result.getString("case_type"), result.getLong("case_id"),
                nullableLong(result, "payment_event_id"), nullableLong(result, "deposit_claim_id"),
                result.getString("reason_code"), result.getString("status"),
                mask(result.getString("normalized_reference")), result.getBigDecimal("event_amount"),
                result.getBigDecimal("contested_amount"), result.getString("currency"),
                nullableLong(result, "receiving_bank_account_id"),
                result.getTimestamp("opened_at").toInstant()));
    }

    private String mask(String reference) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String suffix = reference.substring(Math.max(0, reference.length() - 4));
        return "***" + suffix;
    }

    private static Long nullableLong(java.sql.ResultSet result, String column) throws java.sql.SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }
}
