package tw.vic.elitemic;

import java.util.ArrayList;
import java.util.List;

/** Compares what was written with what should have been read. Punctuation and spaces do not count. */
final class ReadingScore {
    enum Mark { SAME, MISSING, WRONG, EXTRA }
    static final class Part {
        final Mark mark;
        final String text;
        Part(Mark mark, String text) { this.mark = mark; this.text = text; }
    }
    final List<Part> parts = new ArrayList<>();
    final int total, missing, wrong, extra, lostStart;
    final boolean empty;

    ReadingScore(String wanted, String written) {
        String a = letters(wanted), b = letters(written);
        total = a.length();
        empty = b.isEmpty();
        int[][] cost = new int[a.length() + 1][b.length() + 1];
        for (int i = a.length(); i >= 0; i--) for (int j = b.length(); j >= 0; j--) {
            if (i == a.length()) cost[i][j] = b.length() - j;
            else if (j == b.length()) cost[i][j] = a.length() - i;
            else cost[i][j] = Math.min(cost[i + 1][j + 1] + (a.charAt(i) == b.charAt(j) ? 0 : 1), 1 + Math.min(cost[i + 1][j], cost[i][j + 1]));
        }
        int gone = 0, other = 0, added = 0, start = -1;
        for (int i = 0, j = 0; i < a.length() || j < b.length(); ) {
            if (i < a.length() && j < b.length() && cost[i][j] == cost[i + 1][j + 1] + (a.charAt(i) == b.charAt(j) ? 0 : 1)) {
                boolean same = a.charAt(i) == b.charAt(j);
                if (same && start < 0) start = gone;
                if (!same) other++;
                add(same ? Mark.SAME : Mark.WRONG, b.charAt(j));
                i++; j++;
            } else if (i < a.length() && cost[i][j] == 1 + cost[i + 1][j]) { gone++; add(Mark.MISSING, a.charAt(i++)); }
            else { added++; add(Mark.EXTRA, b.charAt(j++)); }
        }
        missing = gone; wrong = other; extra = added; lostStart = Math.max(start, 0);
    }
    private void add(Mark mark, char letter) {
        int last = parts.size() - 1;
        if (last >= 0 && parts.get(last).mark == mark) parts.set(last, new Part(mark, parts.get(last).text + letter));
        else parts.add(new Part(mark, String.valueOf(letter)));
    }
    static String letters(String text) {
        StringBuilder kept = new StringBuilder();
        for (char letter : text.toLowerCase(java.util.Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(letter)) kept.append(letter == '臺' ? '台' : letter);
        return kept.toString();
    }
    int mistakes() { return missing + wrong + extra; }
    @Override public String toString() {
        if (empty) return "沒有出字";
        if (mistakes() == 0) return "全對";
        List<String> said = new ArrayList<>();
        if (missing > 0) said.add("少 " + missing + " 字" + (lostStart >= 2 ? "（開頭就少 " + lostStart + " 字）" : ""));
        if (wrong > 0) said.add("錯 " + wrong + " 字");
        if (extra > 0) said.add("多 " + extra + " 字");
        return String.join("、", said);
    }
}
