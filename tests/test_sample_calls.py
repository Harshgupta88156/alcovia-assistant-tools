"""The eight examples from the brief, compared field for field."""
import pytest
from conftest import raw_data


@pytest.mark.parametrize("sample", raw_data("sample_calls"), ids=lambda s: s["tool"])
def test_sample_call(api, sample):
    assert api.post("/tools/" + sample["tool"], sample["request"]) == sample["response"]
