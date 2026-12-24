from diff_env_var_docs import Diff, diff_var_names, format_markdown, main, var_names
import contextlib
import io
import os
import tempfile
import unittest

TESTDATA_DIR = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "testdata")
OLD_DOCS_PATH = os.path.join(TESTDATA_DIR, "diff_old.json")
NEW_DOCS_PATH = os.path.join(TESTDATA_DIR, "diff_new.json")


class TestVarNames(unittest.TestCase):

    def test_no_vars(self):
        with io.StringIO("{}") as f:
            got, errors = var_names(f)
        self.assertEqual(errors, [])
        self.assertEqual(got, set())

    def test_flattens_groups(self):
        docs = """
        {
            "TOP_VAR": {
                "description": "A var.",
                "type": "string",
                "mode": "HIDDEN"
            },
            "A group": {
                "group_description": "A group.",
                "members": {
                    "GROUP_VAR": {
                        "description": "A var in a group.",
                        "type": "string",
                        "mode": "HIDDEN"
                    },
                    "A nested group": {
                        "group_description": "A nested group.",
                        "members": {
                            "NESTED_VAR": {
                                "description": "A var in a nested group.",
                                "type": "string",
                                "mode": "HIDDEN"
                            }
                        }
                    }
                }
            }
        }
        """
        with io.StringIO(docs) as f:
            got, errors = var_names(f)
        self.assertEqual(errors, [])
        self.assertEqual(got, {"TOP_VAR", "GROUP_VAR", "NESTED_VAR"})

    def test_invalid_file_returns_errors(self):
        with io.StringIO('{"MY_VAR": {"type": "not a type"}}') as f:
            got, errors = var_names(f)
        self.assertIsNone(got)
        self.assertNotEqual(errors, [])


class TestDiffVarNames(unittest.TestCase):

    def test_added_only(self):
        got = diff_var_names({"A"}, {"A", "B", "C"})
        self.assertEqual(got, Diff(added=["B", "C"], removed=[]))

    def test_removed_only(self):
        got = diff_var_names({"A", "B", "C"}, {"A"})
        self.assertEqual(got, Diff(added=[], removed=["B", "C"]))

    def test_added_and_removed(self):
        got = diff_var_names({"A", "B"}, {"A", "C"})
        self.assertEqual(got, Diff(added=["C"], removed=["B"]))

    def test_neither(self):
        got = diff_var_names({"A", "B"}, {"A", "B"})
        self.assertEqual(got, Diff(added=[], removed=[]))

    def test_sorted_by_name(self):
        got = diff_var_names({"ZEBRA", "MANGO"}, {"APPLE", "KIWI"})
        self.assertEqual(got.added, ["APPLE", "KIWI"])
        self.assertEqual(got.removed, ["MANGO", "ZEBRA"])


class TestFormatMarkdown(unittest.TestCase):

    def test_added_only(self):
        got = format_markdown(Diff(added=["A", "B"], removed=[]))
        self.assertEqual(got, "### Added\n\n- `A`\n- `B`\n")

    def test_removed_only(self):
        got = format_markdown(Diff(added=[], removed=["A", "B"]))
        self.assertEqual(got, "### Removed\n\n- `A`\n- `B`\n")

    def test_added_and_removed(self):
        got = format_markdown(Diff(added=["A"], removed=["B"]))
        self.assertEqual(got, "### Added\n\n- `A`\n\n### Removed\n\n- `B`\n")

    def test_neither_prints_nothing(self):
        got = format_markdown(Diff(added=[], removed=[]))
        self.assertEqual(got, "")


class TestMain(unittest.TestCase):

    def run_main(self, old_path: str, new_path: str) -> str:
        """Runs main on the two paths and returns what it wrote to stdout."""
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            main([old_path, new_path])
        return stdout.getvalue()

    def test_fixture_files(self):
        got = self.run_main(OLD_DOCS_PATH, NEW_DOCS_PATH)
        self.assertEqual(
            got, "### Added\n"
            "\n"
            "- `ADDED_VAR`\n"
            "- `ANOTHER_ADDED_VAR`\n"
            "\n"
            "### Removed\n"
            "\n"
            "- `REMOVED_VAR`\n")

    def test_identical_files_print_nothing(self):
        got = self.run_main(OLD_DOCS_PATH, OLD_DOCS_PATH)
        self.assertEqual(got, "")

    def test_var_moved_between_groups_is_neither_added_nor_removed(self):
        old_docs = """
        {
            "MY_VAR": {
                "description": "A var.",
                "type": "string",
                "mode": "HIDDEN"
            }
        }
        """
        new_docs = """
        {
            "A group": {
                "group_description": "A group.",
                "members": {
                    "MY_VAR": {
                        "description": "A var.",
                        "type": "string",
                        "mode": "HIDDEN"
                    }
                }
            }
        }
        """
        with tempfile.NamedTemporaryFile(
                mode="w") as old_file, tempfile.NamedTemporaryFile(
                    mode="w") as new_file:
            old_file.write(old_docs)
            old_file.flush()
            new_file.write(new_docs)
            new_file.flush()
            got = self.run_main(old_file.name, new_file.name)
        self.assertEqual(got, "")

    def test_missing_file(self):
        with tempfile.TemporaryDirectory() as dir_name:
            missing_path = os.path.join(dir_name, "missing.json")
            stderr = io.StringIO()
            with self.assertRaises(SystemExit), contextlib.redirect_stderr(
                    stderr):
                main([OLD_DOCS_PATH, missing_path])
        self.assertIn(
            f"'{missing_path}' does not point to a file", stderr.getvalue())

    def test_invalid_file(self):
        with tempfile.NamedTemporaryFile(mode="w") as invalid_file:
            invalid_file.write('{"MY_VAR": {"type": "not a type"}}')
            invalid_file.flush()
            stderr = io.StringIO()
            with self.assertRaises(SystemExit), contextlib.redirect_stderr(
                    stderr):
                main([invalid_file.name, NEW_DOCS_PATH])
        self.assertIn(f"{invalid_file.name} is invalid:", stderr.getvalue())

    def test_requires_two_paths(self):
        stderr = io.StringIO()
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(stderr):
            main([OLD_DOCS_PATH])
        self.assertIn("usage:", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
