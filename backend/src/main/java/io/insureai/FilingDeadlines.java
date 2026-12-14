package io.insureai;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Insurer-supplied claim filing windows, counted in calendar days from the incident date.
 *
 * <p>Carriers commonly reject claims that are reported or documented late. A linked policy
 * snapshot may carry {@code filingWindows} keyed by claim type, each with optional
 * {@code notifyWithinDays} and {@code documentsWithinDays}. This class turns those windows
 * into dated, status-bearing steps for the customer and the reminder job.
 */
final class FilingDeadlines {
    /** Days before a due date on which a single reminder notification is sent. */
    static final int REMIND_DAYS_AHEAD=2;

    enum Step {
        NOTIFY_INSURER("notifyWithinDays","Notify your insurer of the claim"),
        SUBMIT_DOCUMENTS("documentsWithinDays","Submit all required documents to your insurer");
        final String window, label;
        Step(String window,String label) { this.window=window; this.label=label; }
    }

    enum Status { COMPLETE, DUE, OVERDUE }

    record Deadline(Step step,String label,LocalDate dueOn,long daysRemaining,Status status) {}

    private FilingDeadlines() {}

    /**
     * @param filed whether the customer reported filing with the insurer (completes NOTIFY_INSURER)
     * @param documentsComplete whether the recorded checklist has no outstanding labels
     */
    static List<Deadline> compute(JsonNode snapshot,String kind,LocalDate incident,boolean filed,boolean documentsComplete,LocalDate today) {
        var windows=snapshot.path("filingWindows").path(kind);
        var result=new ArrayList<Deadline>();
        for (var step:Step.values()) {
            var days=windows.path(step.window);
            if (!days.canConvertToInt() || days.asInt()<0) continue;
            var due=incident.plusDays(days.asInt());
            boolean done=step==Step.NOTIFY_INSURER?filed:documentsComplete;
            long remaining=ChronoUnit.DAYS.between(today,due);
            var status=done?Status.COMPLETE:remaining<0?Status.OVERDUE:Status.DUE;
            result.add(new Deadline(step,step.label,due,remaining,status));
        }
        return result;
    }

    static List<Map<String,Object>> view(List<Deadline> deadlines) {
        return deadlines.stream().<Map<String,Object>>map(d->{
            var m=new LinkedHashMap<String,Object>();
            m.put("step",d.step().name());
            m.put("label",d.label());
            m.put("dueOn",d.dueOn().toString());
            m.put("daysRemaining",d.daysRemaining());
            m.put("status",d.status().name());
            return m;
        }).toList();
    }

    /** Human-readable status, shared by the exported summary and reminder messages. */
    static String describe(Status status,long daysRemaining) {
        return switch (status) {
            case COMPLETE -> "done";
            case OVERDUE -> "overdue by "+(-daysRemaining)+" day(s)";
            case DUE -> daysRemaining==0?"due today":daysRemaining+" day(s) left";
        };
    }
}
