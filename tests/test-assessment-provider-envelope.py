#!/usr/bin/env python3
"""H2e.4b reference oracle for fabricated Chat Completions vectors.

No provider client, I/O transport, credentials, or authority over learner state.
"""
import json
import unittest

MODEL = "openai/gpt-oss-20b"
MAX_BYTES = 32768
MAX_DEPTH = 12
MAX_MEMBERS = 64
VERDICTS = {"correta", "parcial", "incorreta", "inconclusiva"}


def bounded_json(raw):
    if not 0 < len(raw) <= MAX_BYTES:
        raise ValueError("size")
    text = raw.decode("utf-8", errors="strict")
    # Keep the reference decoder away from deep recursion before parsing.
    depth = 0
    quoted = escaped = False
    for char in text:
        if quoted:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                quoted = False
        elif char == '"':
            quoted = True
        elif char in "[{":
            depth += 1
            if depth > MAX_DEPTH:
                raise ValueError("depth")
        elif char in "]}":
            depth -= 1
            if depth < 0:
                raise ValueError("depth")

    def members(pairs):
        result = dict(pairs)
        if len(pairs) != len(result) or len(result) > MAX_MEMBERS:
            raise ValueError("members")
        return result

    def invalid_constant(_):
        raise ValueError("constant")

    return json.loads(text, object_pairs_hook=members, parse_constant=invalid_constant)


def simulate(status, raw, *, accepted_ticket=True, before_deadline=True):
    if not accepted_ticket or not before_deadline:
        return "ignored", None
    if status != 200:
        return "technical", None
    try:
        envelope = bounded_json(raw)
        if not isinstance(envelope, dict) or envelope.get("model") != MODEL:
            raise ValueError("model")
        choices = envelope.get("choices")
        if not isinstance(choices, list) or len(choices) != 1:
            raise ValueError("choices")
        choice = choices[0]
        if not isinstance(choice, dict):
            raise ValueError("choice")
        if type(choice.get("index")) is not int or choice["index"] != 0:
            raise ValueError("index")
        if choice.get("finish_reason") != "stop":
            raise ValueError("finish")
        message = choice.get("message")
        if not isinstance(message, dict) or message.get("role") != "assistant":
            raise ValueError("role")
        if any(message.get(k) is not None for k in ("refusal", "tool_calls", "function_call")):
            raise ValueError("not a plain response")
        content = message.get("content")
        if not isinstance(content, str):
            raise ValueError("content")
        payload = bounded_json(content.encode("utf-8", errors="strict"))
        if not isinstance(payload, dict) or set(payload) != {"result"}:
            raise ValueError("schema")
        result = payload["result"]
        if not isinstance(result, str) or result not in VERDICTS:
            raise ValueError("result")
        return "candidate", result
    except (UnicodeError, ValueError):
        return "technical", None


def fixture(*, content='{"result":"parcial"}', message=None, choice=None, outer=None):
    obj = {"model": MODEL, "choices": [{
        "index": 0, "finish_reason": "stop",
        "message": {"role": "assistant", "content": content, **(message or {})},
        **(choice or {}),
    }], **(outer or {})}
    return json.dumps(obj, separators=(",", ":")).encode("ascii")


class EnvelopeVectors(unittest.TestCase):
    def test_results(self):
        for result in sorted(VERDICTS):
            with self.subTest(result=result):
                self.assertEqual(simulate(200, fixture(content=json.dumps({"result": result}))),
                                 ("candidate", result))

    def test_provider_boundary(self):
        vectors = [
            fixture(choice={"finish_reason": "length"}), fixture(content=None),
            fixture(message={"refusal": "fabricada"}), fixture(message={"tool_calls": []}),
            fixture(message={"role": "user"}), fixture(choice={"index": False}),
            fixture(choice={"index": 1}), fixture(choice={"index": 0.0}),
            fixture(outer={"model": "fabricado"}), fixture(outer={"choices": []}),
            fixture(outer={"choices": [{}, {}]}), fixture(outer={"choices": [None]}),
        ]
        for number, raw in enumerate(vectors):
            with self.subTest(number=number):
                self.assertEqual(simulate(200, raw), ("technical", None))

    def test_strict_decoding(self):
        raw = fixture()
        vectors = [
            raw[:-1], raw + b" lixo", raw + b"\xff", b'{"model":"x",' + raw[1:],
            fixture(content='{"result":"parcial","result":"parcial"}'),
            fixture(content='{"result":"parcial","feedback":"fabricado"}'),
            fixture(content='{"result":[]}'), fixture(content='"parcial"'),
            fixture(content="NaN"), fixture(content="\ud800"),
            fixture(outer={"metadata": {"n": float("nan")}}),
            fixture(outer={"metadata": {str(i): i for i in range(MAX_MEMBERS + 1)}}),
            raw[:-1] + b',"aux":' + b"[" * MAX_DEPTH + b"0" + b"]" * MAX_DEPTH + b"}",
        ]
        for number, malformed in enumerate(vectors):
            with self.subTest(number=number):
                self.assertEqual(simulate(200, malformed), ("technical", None))

    def test_exact_bytes_and_inert_metadata(self):
        raw = fixture(outer={"usage": {"total_tokens": 999}, "aux": "[]{}"})
        exact = raw.ljust(MAX_BYTES, b" ")
        self.assertEqual(simulate(200, exact), ("candidate", "parcial"))
        self.assertEqual(simulate(200, exact + b" "), ("technical", None))

    def test_status_and_attempt_state(self):
        raw = fixture()
        self.assertEqual(simulate(429, raw), ("technical", None))
        self.assertEqual(simulate(200, raw, accepted_ticket=False), ("ignored", None))
        self.assertEqual(simulate(200, raw, before_deadline=False), ("ignored", None))


if __name__ == "__main__":
    unittest.main()
