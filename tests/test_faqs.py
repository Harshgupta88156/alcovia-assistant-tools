"""The right entry first, the outdated one never, and nothing when the FAQs do not cover it."""
import pytest


def found(api, query, caller_id="P001"):
    return [r["faq_id"] for r in api.ok(caller_id, "search_faqs", query=query)["results"]]


@pytest.mark.parametrize(
    "query, expected",
    [
        ("How do I reschedule a session?", "F017"),
        ("how many hours notice to move a session", "F017"),
        ("what is the refund policy", "F018"),
        ("can I get my money back", "F018"),
    ],
)
def test_only_the_latest_version_of_a_repeated_question(api, query, expected):
    """F002 and F003 are old answers with different numbers. Not even as a second result."""
    ids = found(api, query)
    assert ids[0] == expected
    assert not {"F002", "F003"} & set(ids)


@pytest.mark.parametrize(
    "query, expected",
    [
        ("are there sessions during Christmas", "F016"),
        ("sessions on 31 December", "F016"),
        ("workshop timings", "F009"),
        ("I want a different mentor", "F010"),
        ("can we pause for board exams", "F011"),
        ("can I pay by UPI", "F014"),
        ("discount for my second child", "F015"),
        ("what happens if my child missed a session", "F005"),
        ("who can see my child's data", "F019"),
        ("help with college applications", "F024"),
        ("whatsapp support hours", "F022"),
        ("where do I download the app", "F008"),
        ("what is Alcovia", "F001"),
    ],
)
def test_everyday_wording_finds_the_right_entry(api, query, expected):
    assert found(api, query)[0] == expected


@pytest.mark.parametrize(
    "query",
    [
        "how much does the programme cost",  # no FAQ gives the fee; F015 only mentions the word
        "what is the programme fee",
        "cancellation policy",
        "do you offer swimming lessons",
        "what is the wifi password",
        "coach's home address",
        "what is it",
    ],
)
def test_questions_the_faqs_do_not_cover_return_nothing(api, query):
    assert found(api, query) == []


def test_result_has_only_the_documented_fields(api):
    result = api.ok("C01", "search_faqs", query="refund")["results"][0]
    assert set(result) == {"faq_id", "question", "answer", "updated_at"}  # no audience or category
