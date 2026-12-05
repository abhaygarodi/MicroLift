package com.microlift.campaignservice.funds;

import com.microlift.campaignservice.dto.RaisedTotal;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reads raised totals for the nightly comparison with the donation ledger. Changes nothing. */
@Component
public class RaisedTotals {

    /** The most campaigns one call may ask about. */
    public static final int MAX_CAMPAIGNS = 200;

    private final JdbcTemplate jdbc;

    public RaisedTotals(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The totals of the campaigns that exist; an ID nobody knows is simply left out. */
    public List<RaisedTotal> of(List<Long> campaignIds) {
        if (campaignIds.isEmpty()) {
            return List.of();
        }
        if (campaignIds.size() > MAX_CAMPAIGNS) {
            throw new IllegalArgumentException("Ask about at most " + MAX_CAMPAIGNS + " campaigns at a time");
        }
        String placeholders = String.join(", ", Collections.nCopies(campaignIds.size(), "?"));
        return jdbc.query("""
                SELECT c.id, c.raised_amount_minor,
                       COALESCE((SELECT SUM(CASE WHEN k.kind = 'CAPTURED' THEN k.amount_minor ELSE -k.amount_minor END)
                                 FROM campaign_contributions k WHERE k.campaign_id = c.id), 0)
                FROM campaigns c
                WHERE c.id IN (%s)
                ORDER BY c.id""".formatted(placeholders),
                (row, n) -> new RaisedTotal(row.getLong(1), row.getLong(2), row.getLong(3)), campaignIds.toArray());
    }
}
