"""Lists the environment variables added and removed between two environment
variable documentation files.

Usage:
    python diff_env_var_docs.py OLD_DOCS_PATH NEW_DOCS_PATH

Prints markdown that can be pasted into release notes: an "Added" list and a
"Removed" list, each sorted by name. A list with nothing in it is left out, and
nothing is printed when neither file adds or removes a variable.

Variables are compared by name only, so a variable that moved between groups
is neither added nor removed.

See ./README.md for instructions on how to run this script locally.
"""

import argparse
import dataclasses
import env_var_docs.errors_formatter
import env_var_docs.parser
import os
import sys
import typing
# Needed for <3.10
from typing import Union
# Needed for <3.9
from typing import List, Set, Tuple


def errorexit(msg: str) -> None:
    """Logs a message and exits."""
    sys.stderr.write(msg + "\n")
    sys.exit(1)


@dataclasses.dataclass
class Diff:
    """The variables added and removed between two documentation files."""

    added: List[str]
    """Names in the new file but not the old one, sorted."""

    removed: List[str]
    """Names in the old file but not the new one, sorted."""


def main(argv: Union[List[str], None] = None) -> None:
    """Prints the markdown diff of the two files named in argv.

    argv defaults to the command line arguments.
    """
    args = parse_args(argv)
    old_names = read_var_names(args.old_docs_path)
    new_names = read_var_names(args.new_docs_path)
    sys.stdout.write(format_markdown(diff_var_names(old_names, new_names)))


def parse_args(argv: Union[List[str], None]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description=
        "Prints the environment variables added and removed between two "
        "environment variable documentation files as markdown.")
    parser.add_argument(
        "old_docs_path", help="Path to the older env-var-docs.json.")
    parser.add_argument(
        "new_docs_path", help="Path to the newer env-var-docs.json.")
    return parser.parse_args(argv)


def read_var_names(docs_path: str) -> Set[str]:
    """Returns the names of every variable in the documentation file at
    docs_path.

    Exits if docs_path is not a file or the file has parsing errors.
    """
    if not os.path.isfile(docs_path):
        errorexit(f"'{docs_path}' does not point to a file")

    with open(docs_path) as docs_file:
        names, parse_errors = var_names(docs_file)
    if len(parse_errors) != 0:
        msg = f"{docs_path} is invalid:\n"
        msg += env_var_docs.errors_formatter.format(parse_errors)
        errorexit(msg)

    assert names is not None  # appease mypy
    return names


def var_names(
    docs_file: typing.TextIO
) -> Tuple[Union[Set[str], None], List[env_var_docs.parser.NodeParseError]]:
    """If docs_file has no parsing errors, returns the names of every variable
    in it, with groups flattened. Otherwise returns the parsing errors.
    """
    names: Set[str] = set()

    def add(node: env_var_docs.parser.Node):
        if isinstance(node.details, env_var_docs.parser.Variable):
            names.add(node.name)

    errors = env_var_docs.parser.visit(docs_file, add)
    if len(errors) != 0:
        return None, errors

    return names, []


def diff_var_names(old_names: Set[str], new_names: Set[str]) -> Diff:
    """Returns the names added to and removed from old_names to get new_names,
    each sorted.
    """
    return Diff(
        added=sorted(new_names - old_names),
        removed=sorted(old_names - new_names))


def format_markdown(diff: Diff) -> str:
    """Formats a Diff as markdown for release notes.

    Returns the empty string if nothing was added or removed.
    """
    sections = []
    if diff.added:
        sections.append(_format_list("Added", diff.added))
    if diff.removed:
        sections.append(_format_list("Removed", diff.removed))
    return "\n".join(sections)


def _format_list(title: str, names: List[str]) -> str:
    """Formats names as a markdown list under a heading, ending in a newline."""
    lines = [f"### {title}", ""]
    for name in names:
        lines.append(f"- `{name}`")
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    main()
