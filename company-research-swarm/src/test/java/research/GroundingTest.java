package research;

import org.junit.jupiter.api.Test;
import research.agents.Grounding;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GroundingTest {

    @Test
    void quoteIsFoundDespiteCaseSpacingAndQuoteStyles() {
        String page = "Acme Ledger was  founded in 2015.\n\nIt calls its API the “Ledger Core” — used by 4,000 firms.";
        assertTrue(Grounding.quoteFound("acme ledger was founded in 2015", page));
        assertTrue(Grounding.quoteFound("calls its API the \"Ledger Core\" - used by 4,000 firms.", page));
        assertFalse(Grounding.quoteFound("Acme Ledger was founded in 2016", page));
        assertFalse(Grounding.quoteFound("   ", page));
    }

    @Test
    void numbersIgnoreSingleDigitsAndCommas() {
        assertEquals(Set.of("2019", "8000", "1.2"), Grounding.numbers("In 2019 it had 8,000 staff, 3 offices and $1.2B."));
    }

    @Test
    void findsANumberTheEvidenceLacks() {
        assertNull(Grounding.firstMissingNumber("Founded in 2015 with 40 staff", "founded in 2015 ... 40 people"));
        assertEquals("5000", Grounding.firstMissingNumber("It has 5,000 employees", "it has many employees"));
        assertNull(Grounding.firstMissingNumber("It has three offices", "3 offices"));
    }
}
