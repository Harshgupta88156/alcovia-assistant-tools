"""Black-box tests: they talk to the running service over HTTP, and each starts from a fresh /reset.

Start the service first. BASE_URL changes the address. The tests clear actions_log.jsonl.
"""
import json
import os
import urllib.error
import urllib.request

import pytest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE_URL = os.environ.get("BASE_URL", "http://127.0.0.1:8080")
ROLES = {"ST": "teen", "P0": "parent", "C0": "coach"}


def raw_data(name):
    """The files as given, read independently of the service."""
    with open(os.path.join(ROOT, "data", name + ".json"), encoding="utf-8") as f:
        return json.load(f)


class Api:
    def __init__(self, url, log_path):
        self.url = url
        self.log_path = log_path

    def http(self, method, path, raw=None):
        headers = {"Content-Type": "application/json"}
        request = urllib.request.Request(self.url + path, data=raw, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request) as response:
                return response.status, json.load(response)
        except urllib.error.HTTPError as error:
            return error.code, json.load(error)

    def post(self, path, body):
        return self.http("POST", path, json.dumps(body).encode())[1]

    def call(self, caller_id, tool, role=None, **args):
        """The whole response. The role follows from the id ('P001' is a parent) unless given."""
        role = role or ROLES[caller_id[:2]]
        return self.post("/tools/" + tool, {"caller_id": caller_id, "role": role, "args": args})

    def ok(self, caller_id, tool, **args):
        response = self.call(caller_id, tool, **args)
        assert response["ok"], response
        return response["data"]

    def refused(self, code, caller_id, tool, **args):
        """Check the call is refused with this code and nothing is logged. Returns the message."""
        before = self.log()
        response = self.call(caller_id, tool, **args)
        assert response["ok"] is False, response
        assert response["error"]["code"] == code, response
        assert self.log() == before
        return response["error"]["message"]

    def move(self, caller_id, session_id, new_datetime):
        return self.ok(caller_id, "reschedule_session", session_id=session_id, new_datetime=new_datetime)

    def session_ids(self, caller_id, student_id, **args):
        sessions = self.ok(caller_id, "list_sessions", student_id=student_id, **args)["sessions"]
        return [s["session_id"] for s in sessions]

    def session(self, caller_id, student_id, session_id):
        sessions = self.ok(caller_id, "list_sessions", student_id=student_id)["sessions"]
        return next(s for s in sessions if s["session_id"] == session_id)

    def log(self):
        with open(self.log_path, encoding="utf-8") as f:
            return [json.loads(line) for line in f]


@pytest.fixture
def api():
    service = Api(BASE_URL, os.path.join(ROOT, "actions_log.jsonl"))
    try:
        service.post("/reset", {})
    except urllib.error.URLError:
        pytest.exit(f"No service at {BASE_URL}. Start it first: ./mvnw spring-boot:run")
    return service
