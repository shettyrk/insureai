package io.insureai;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static io.insureai.FilingDeadlines.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class FilingDeadlinesTest {
    final ObjectMapper json=new ObjectMapper();
    final LocalDate incident=LocalDate.of(2026,3,1);

    com.fasterxml.jackson.databind.JsonNode snapshot(String windows)throws Exception {
        return json.readTree("{\"filingWindows\":"+windows+"}");
    }

    @Test void datesAreCountedFromTheIncident()throws Exception {
        var due=FilingDeadlines.compute(snapshot("{\"MOTOR\":{\"notifyWithinDays\":2,\"documentsWithinDays\":15}}"),"MOTOR",incident,false,false,incident);
        assertEquals(2,due.size());
        assertEquals(LocalDate.of(2026,3,3),due.get(0).dueOn());
        assertEquals(LocalDate.of(2026,3,16),due.get(1).dueOn());
        assertEquals(15,due.get(1).daysRemaining());
        assertTrue(due.stream().allMatch(d->d.status()==DUE));
    }

    @Test void overdueAndCompletedSteps()throws Exception {
        var later=incident.plusDays(5);
        var due=FilingDeadlines.compute(snapshot("{\"CASHLESS\":{\"notifyWithinDays\":1,\"documentsWithinDays\":3}}"),"CASHLESS",incident,true,false,later);
        assertEquals(COMPLETE,due.get(0).status());
        assertEquals(OVERDUE,due.get(1).status());
        assertEquals("overdue by 2 day(s)",FilingDeadlines.describe(due.get(1).status(),due.get(1).daysRemaining()));
        assertEquals("due today",FilingDeadlines.describe(DUE,0));
    }

    @Test void missingOrOtherClaimTypeWindowsProduceNoDeadlines()throws Exception {
        assertTrue(FilingDeadlines.compute(json.readTree("{}"),"MOTOR",incident,false,false,incident).isEmpty());
        assertTrue(FilingDeadlines.compute(snapshot("{\"MOTOR\":{\"notifyWithinDays\":2}}"),"REIMBURSEMENT",incident,false,false,incident).isEmpty());
        var partial=FilingDeadlines.compute(snapshot("{\"MOTOR\":{\"documentsWithinDays\":7}}"),"MOTOR",incident,false,true,incident);
        assertEquals(1,partial.size());
        assertEquals(FilingDeadlines.Step.SUBMIT_DOCUMENTS,partial.getFirst().step());
        assertEquals(COMPLETE,partial.getFirst().status());
    }
}
