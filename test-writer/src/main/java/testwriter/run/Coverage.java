package testwriter.run;

import java.util.List;

/**
 * How much of the class under test the tests ran, from JaCoCo.
 *
 * @param linesCovered     lines run at least once
 * @param linesTotal       lines with code on them
 * @param branchesCovered  if/else and switch outcomes taken
 * @param branchesTotal    all if/else and switch outcomes
 * @param missedLines      line numbers never run
 * @param partlyCovered    line numbers where only some branch outcomes were taken
 */
public record Coverage(int linesCovered, int linesTotal, int branchesCovered, int branchesTotal,
                       List<Integer> missedLines, List<Integer> partlyCovered) {

    public int linePercent() {
        return linesTotal == 0 ? 100 : (int) Math.round(100.0 * linesCovered / linesTotal);
    }

    public int branchPercent() {
        return branchesTotal == 0 ? 100 : (int) Math.round(100.0 * branchesCovered / branchesTotal);
    }

    public String oneLine() {
        return "lines " + linePercent() + "% (" + linesCovered + "/" + linesTotal + "), branches "
                + branchPercent() + "% (" + branchesCovered + "/" + branchesTotal + ")";
    }
}
