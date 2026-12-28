import base64
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

from fastapi import HTTPException
import app as gateway
from app import ActionPlan, ActionType, AgentRequest, DecisionResponse, _image_data_url


def valid_payload(**overrides):
    raw = b"\\xff\\xd8\\xff\\xe0test"
    frame = {
        "frameId": "frame-1",
        "width": 1280,
        "height": 576,
        "rotationDegrees": 0,
        "capturedAtEpochMs": 1000,
        "mimeType": "image/jpeg",
        "imageBase64": base64.b64encode(raw).decode("ascii"),
    }
    payload = {
        "requestId": "request-1",
        "productId": "jcc_cn",
        "region": "CN",
        "setId": 19,
        "gamePatch": "19.2d",
        "locale": "zh_CN",
        "screenState": "IN_GAME",
        "frame": frame,
        "observation": {
            "frameId": "frame-1",
            "screenState": "IN_GAME",
            "stage": None,
            "gold": None,
            "health": None,
            "level": None,
            "experience": None,
            "shop": [],
            "board": [],
            "augmentChoices": [],
        },
        "allowedActions": ["NO_OP"],
        "recentMemory": [],
    }
    payload.update(overrides)
    return payload


def fake_client(decision):
    parse = Mock(return_value=SimpleNamespace(output_parsed=decision))
    return SimpleNamespace(responses=SimpleNamespace(parse=parse))


class ImagePayloadTests(unittest.TestCase):
    def test_accepts_jpeg_with_signature(self):
        raw = b"\\xff\\xd8\\xff\\xe0test"
        encoded = base64.b64encode(raw).decode("ascii")
        result = _image_data_url({"mimeType": "image/jpeg", "imageBase64": encoded})
        self.assertTrue(result.startswith("data:image/jpeg;base64,"))

    def test_rejects_invalid_base64(self):
        with self.assertRaises(HTTPException) as context:
            _image_data_url({"mimeType": "image/jpeg", "imageBase64": "%%%"})
        self.assertEqual(context.exception.status_code, 422)

    def test_rejects_mime_signature_mismatch(self):
        encoded = base64.b64encode(b"not-a-png").decode("ascii")
        with self.assertRaises(HTTPException) as context:
            _image_data_url({"mimeType": "image/png", "imageBase64": encoded})
        self.assertEqual(context.exception.status_code, 422)


class GatewayDecisionTests(unittest.TestCase):
    def setUp(self):
        self.no_op = DecisionResponse(
            requestId="request-1",
            action=ActionPlan(
                actionId="action-1",
                type=ActionType.NO_OP,
                targetIndex=None,
                **{"from": None},
                to=None,
                rationale="No safe action is currently grounded.",
                basedOnFrameId="frame-1",
            ),
            strategicSummary="Wait for a clearer observation.",
            uncertainty=[],
            requiresFreshObservation=False,
        )

    def test_rejects_missing_or_wrong_bearer_token(self):
        payload = AgentRequest.model_validate(valid_payload())
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", fake_client(self.no_op)):
            with self.assertRaises(HTTPException) as context:
                gateway.decide(payload, authorization="Bearer wrong")
        self.assertEqual(context.exception.status_code, 401)

    def test_rejects_observation_from_another_frame_before_model_call(self):
        raw = valid_payload()
        raw["observation"]["frameId"] = "old-frame"
        payload = AgentRequest.model_validate(raw)
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", fake_client(self.no_op)) as model:
            with self.assertRaises(HTTPException) as context:
                gateway.decide(payload, authorization="Bearer secret")
        self.assertEqual(context.exception.status_code, 422)
        model.responses.parse.assert_not_called()

    def test_rejects_non_game_screen_before_model_call(self):
        raw = valid_payload(screenState="LOBBY")
        payload = AgentRequest.model_validate(raw)
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", fake_client(self.no_op)) as model:
            with self.assertRaises(HTTPException) as context:
                gateway.decide(payload, authorization="Bearer secret")
        self.assertEqual(context.exception.status_code, 409)
        model.responses.parse.assert_not_called()

    def test_accepts_one_structured_decision_for_matching_frame(self):
        payload = AgentRequest.model_validate(valid_payload())
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", fake_client(self.no_op)):
            result = gateway.decide(payload, authorization="Bearer secret")
        self.assertEqual(result.requestId, "request-1")
        self.assertEqual(result.action.type, ActionType.NO_OP)

    def test_rejects_model_action_outside_client_allowlist(self):
        disallowed = DecisionResponse(
            requestId="request-1",
            action=ActionPlan(
                actionId="action-2",
                type=ActionType.BUY_SHOP_SLOT,
                targetIndex=0,
                **{"from": None},
                to=None,
                rationale="Attempted disallowed action.",
                basedOnFrameId="frame-1",
            ),
            strategicSummary="Should be rejected.",
            uncertainty=[],
            requiresFreshObservation=False,
        )
        payload = AgentRequest.model_validate(valid_payload())
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", fake_client(disallowed)):
            with self.assertRaises(HTTPException) as context:
                gateway.decide(payload, authorization="Bearer secret")
        self.assertEqual(context.exception.status_code, 502)

    def test_rejects_unconfigured_model_provider(self):
        payload = AgentRequest.model_validate(valid_payload())
        with patch.object(gateway, "ACCESS_TOKEN", "secret"), patch.object(gateway, "client", None):
            with self.assertRaises(HTTPException) as context:
                gateway.decide(payload, authorization="Bearer secret")
        self.assertEqual(context.exception.status_code, 503)


if __name__ == "__main__":
    unittest.main()
