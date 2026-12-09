import unittest
from style_guard import check, report

H = 'diff --git a/X.java b/X.java\n--- a/X.java\n+++ b/X.java\n'


def d(*lines, start=10):
    return H + '@@ -%d,0 +%d,%d @@\n' % (start, start, len(lines)) + '\n'.join(lines) + '\n'


class StyleGuardTest(unittest.TestCase):
    def test_clean_lines_pass(self):
        self.assertEqual(check(d('+    int a = 1;', '+    if (a) {', '+    }')), [])

    def test_tab_indent_fails_with_line_number(self):
        self.assertEqual(check(d('+    ok();', '+\tbad();')), [('X.java', 11, 'tab in indentation (use 4 spaces)')])

    def test_tab_inside_line_is_not_indentation(self):
        self.assertEqual(check(d('+    a = 1; \t// note')), [])

    def test_crlf_fails(self):
        self.assertEqual([r for _, _, r in check(d('+    a();\r'))], ['CRLF line ending (use LF)'])

    def test_brace_on_own_line_fails(self):
        self.assertEqual([n for _, n, _ in check(d('+    void f()', '+    {', '+    }'))], [11])

    def test_initializer_block_after_open_brace_passes(self):
        self.assertEqual(check(d('+    new Foo() {', '+        {', '+            x();', '+        }')), [])

    def test_brace_after_context_line_fails(self):
        diff = H + '@@ -4,2 +4,3 @@\n     void f()\n+    {\n     x();\n'
        self.assertEqual([n for _, n, _ in check(diff)], [5])

    def test_trailing_whitespace_is_not_enforced(self):
        self.assertEqual(check(d('+    a();   ')), [])

    def test_missing_final_newline_on_changed_last_line_fails(self):
        diff = H + '@@ -3 +3 @@\n-}\n+}\n\\ No newline at end of file\n'
        self.assertEqual(check(diff), [('X.java', 3, 'no newline at end of file')])

    def test_removing_missing_newline_marker_on_old_side_passes(self):
        diff = H + '@@ -3 +3 @@\n-}\n\\ No newline at end of file\n+}\n'
        self.assertEqual(check(diff), [])

    def test_removed_lines_and_non_java_are_ignored(self):
        diff = ('diff --git a/a.xml b/a.xml\n--- a/a.xml\n+++ b/a.xml\n@@ -1 +1 @@\n-x\n+\tx\n'
                + H + '@@ -5 +5,0 @@\n-\told();\n')
        self.assertEqual(check(diff), [])

    def test_new_file_without_final_newline_fails(self):
        diff = ('diff --git a/N.java b/N.java\n--- /dev/null\n+++ b/N.java\n@@ -0,0 +1 @@\n+class N {}\n'
                '\\ No newline at end of file\n')
        self.assertEqual(check(diff), [('N.java', 1, 'no newline at end of file')])

    def test_report_lists_violations(self):
        self.assertIn('`X.java:11`', report(check(d('+ok', '+\tbad'))))
        self.assertIn('No style violations', report([]))


if __name__ == '__main__':
    unittest.main()
