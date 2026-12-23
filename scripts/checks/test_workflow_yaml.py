import unittest

from workflow_yaml import iter_uses_references

SHA = "0123456789abcdef0123456789abcdef01234567"


class UsesReferencesTest(unittest.TestCase):
    def test_parses_mapping_locations_without_comments_or_block_text(self) -> None:
        fixture = f'''\
name: policy
jobs:
  reusable:
    uses: "owner/workflows/.github/workflows/check.yml@{SHA}" # reviewed
  steps:
    runs-on: ubuntu-latest
    steps:
      # - uses: actions/checkout@v4
      - uses: 'actions/checkout@{SHA}' # v4
      - run: |
          echo "uses: owner/action@main"
'''
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (4, f"owner/workflows/.github/workflows/check.yml@{SHA}"),
                (9, f"actions/checkout@{SHA}"),
            ],
        )

    def test_parses_flow_style_references(self) -> None:
        fixture = f"""\
jobs: {{ pinned: {{ uses: actions/checkout@{SHA} }}, mutable: {{ uses: owner/action@main }} }}
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (1, f"actions/checkout@{SHA}"),
                (1, "owner/action@main"),
            ],
        )

    def test_parses_quoted_and_escaped_block_style_keys(self) -> None:
        fixture = f"""\
jobs:
  test:
    steps:
      - "uses": owner/action@main
      - "us\\x65s": owner/other@latest
      - "us\\u0065s": actions/checkout@{SHA}
      - 'uses': actions/checkout@{SHA}
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (4, "owner/action@main"),
                (5, "owner/other@latest"),
                (6, f"actions/checkout@{SHA}"),
                (7, f"actions/checkout@{SHA}"),
            ],
        )

    def test_parses_folded_and_literal_uses_scalars(self) -> None:
        fixture = f"""\
jobs:
  test:
    steps:
      - uses: >-
          owner/folded@main
      - uses: |
          owner/literal@latest
      - uses: >-
          actions/checkout@{SHA}
      - uses: |-
          actions/checkout@{SHA}
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (4, "owner/folded@main"),
                (6, "owner/literal@latest"),
                (8, f"actions/checkout@{SHA}"),
                (10, f"actions/checkout@{SHA}"),
            ],
        )

    def test_parses_explicit_mapping_uses_keys(self) -> None:
        fixture = f"""\
jobs:
  test:
    steps:
      - ? uses
        : owner/explicit@main
      - ? "us\\x65s"
        : actions/checkout@{SHA}
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (4, "owner/explicit@main"),
                (6, f"actions/checkout@{SHA}"),
            ],
        )

    def test_parses_flow_sequence_mapping_pairs(self) -> None:
        fixture = (
            f"steps: [uses: owner/sequence@main, uses: actions/checkout@{SHA}]\n"
        )
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (1, "owner/sequence@main"),
                (1, f"actions/checkout@{SHA}"),
            ],
        )

    def test_fails_closed_on_multiline_aliased_and_tagged_keys(self) -> None:
        fixture = """\
uses_key: &uses-key uses
jobs:
  test:
    steps:
      - "u\\
          ses": owner/multiline@main
      - *uses-key: owner/alias@main
      - !!str uses: owner/tagged@main
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(
            references,
            [
                (5, "<unsupported multiline, tagged, anchored, or aliased mapping key>"),
                (7, "<unsupported multiline, tagged, anchored, or aliased mapping key>"),
                (8, "<unsupported multiline, tagged, anchored, or aliased mapping key>"),
            ],
        )

    def test_does_not_treat_github_expressions_as_yaml_flow_mappings(self) -> None:
        fixture = f"""\
if: ${{{{ always() && !contains(needs.*.result, 'failure') }}}}
steps:
  - uses: actions/checkout@{SHA}
"""
        references = list(iter_uses_references(fixture))

        self.assertEqual(references, [(3, f"actions/checkout@{SHA}")])

    def test_block_scalar_ends_at_inferred_content_indentation(self) -> None:
        fixture = '''\
jobs:
  steps:
    runs-on: ubuntu-latest
    steps:
      - name: |
          Multiline step name
        uses: actions/checkout@v4
'''
        references = list(iter_uses_references(fixture))

        self.assertEqual(references, [(7, "actions/checkout@v4")])


if __name__ == "__main__":
    unittest.main()
