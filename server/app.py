import base64
import hmac
import json
import os
from enum import Enum
from typing import Any, Literal

from fastapi import FastAPI, Header, HTTPException
from openai import OpenAI
from pydantic import BaseModel, ConfigDict, Field

MODEL = os.getenv("AGENT_MODEL", "gpt-6.3-astra")
API_KEY = os.getenv("OPENAI_API_KEY", "")
ACCESS_TOKEN = os.getenv("AGENT_GATEWAY_BEARER_TOKEN", "")
client = OpenAI(api_key=API_KEY) if API_KEY else None
app = FastAPI(title="JCC S19 Cloud Agent Gateway", version="0.1.0")

SYSTEM_PROMPT = """
You are the strategic brain for the mainland-China 金铲铲之战 S19 client, not PC TFT.
Analyze the supplied current screenshot, structured observation, and bounded match memory together.
Only use facts supported by the screenshot, supplied structured state, or explicitly verified S19 CN knowledge.
Never silently substitute PC 云顶之弈/TFT or another region's rules, pool sizes, shop odds, champions, augments, or item effects.
If a key fact is uncertain, include it in uncertainty and choose NO_OP or requiresFreshObservation=true.
Return exactly one bounded next action. Do not plan a sequence of clicks.
Respect allowedActions. Never return an action outside that list.
Never invent coordinates: MOVE_UNIT coordinates must be normalized to [0,1] and grounded in the screenshot.
Prefer a fresh observation instead of acting on stale, occluded, transitional, or ambiguous screens.
Do not claim an action has succeeded; the Android client will verify it after execution.
""".strip()

class ActionType(str, Enum):
    BUY_SHOP_SLOT = "BUY_SHOP_SLOT"
    BUY_XP = "BUY_XP"
    REFRESH_SHOP = "REFRESH_SHOP"
    SELL_BOARD_UNIT = "SELL_BOARD_UNIT"
    SELL_BENCH_UNIT = "SELL_BENCH_UNIT"
    MOVE_UNIT = "MOVE_UNIT"
    CHOOSE_AUGMENT = "CHOOSE_AUGMENT"
    EQUIP_ITEM = "EQUIP_ITEM"
    NO_OP = "NO_OP"

class Point(BaseModel):
    model_config = ConfigDict(extra="forbid")
    x: float = Field(ge=0, le=1)
    y: float = Field(ge=0, le=1)

class ActionPlan(BaseModel):
    model_config = ConfigDict(extra="forbid")
    actionId: str
    type: ActionType
    targetIndex: int | None
    from_: Point | None = Field(alias="from")
    to: Point | None
    rationale: str
    basedOnFrameId: str

class DecisionResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")
    requestId: str
    action: ActionPlan
    strategicSummary: str
    uncertainty: list[str]
    requiresFreshObservation: bool

class AgentRequest(BaseModel):
    model_config = ConfigDict(extra="allow")
    requestId: str
    productId: Literal["jcc_cn"]
    region: Literal["CN"]
    setId: Literal[19]
    gamePatch: str
    locale: Literal["zh_CN"]
    screenState: str
    frame: dict[str, Any]
    observation: dict[str, Any]
    allowedActions: list[ActionType]
    recentMemory: list[dict[str, Any]] = Field(max_length=30)

def _image_data_url(frame: dict[str, Any]) -> str:
    mime = frame.get("mimeType")
    if mime not in ("image/jpeg", "image/png"):
        raise HTTPException(status_code=422, detail="unsupported_image_mime")
    encoded = frame.get("imageBase64", "")
    try:
        raw = base64.b64decode(encoded, validate=True)
    except Exception:
        raise HTTPException(status_code=422, detail="invalid_image_base64")
    if not raw or len(raw) > 8_000_000:
        raise HTTPException(status_code=413, detail="image_payload_size_invalid")
    if mime == "image/jpeg" and not raw.startswith(b"\xff\xd8\xff"):
        raise HTTPException(status_code=422, detail="jpeg_signature_mismatch")
    if mime == "image/png" and not raw.startswith(b"\x89PNG\r\n\x1a\n"):
        raise HTTPException(status_code=422, detail="png_signature_mismatch")
    return f"data:{mime};base64,{encoded}"

@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok" if client and ACCESS_TOKEN else "not_configured"}

@app.post("/v1/agent/decide", response_model=DecisionResponse)
def decide(payload: AgentRequest, authorization: str = Header(default="")) -> DecisionResponse:
    expected = f"Bearer {ACCESS_TOKEN}"
    if not ACCESS_TOKEN or not hmac.compare_digest(authorization, expected):
        raise HTTPException(status_code=401, detail="unauthorized")
    if client is None:
        raise HTTPException(status_code=503, detail="model_provider_not_configured")
    if payload.screenState != "IN_GAME":
        raise HTTPException(status_code=409, detail="not_in_game")
    frame_id = str(payload.frame.get("frameId", ""))
    if not frame_id or payload.observation.get("frameId") != frame_id:
        raise HTTPException(status_code=422, detail="frame_id_mismatch")
    image_url = _image_data_url(payload.frame)
    context = {
        "requestId": payload.requestId,
        "productId": payload.productId,
        "region": payload.region,
        "setId": payload.setId,
        "gamePatch": payload.gamePatch,
        "locale": payload.locale,
        "screenState": payload.screenState,
        "observation": payload.observation,
        "recentMemory": payload.recentMemory,
        "allowedActions": [item.value for item in payload.allowedActions],
        "frameId": frame_id,
    }
    try:
        response = client.responses.parse(
            model=MODEL,
            input=[
                {"role": "system", "content": SYSTEM_PROMPT},
                {
                    "role": "user",
                    "content": [
                        {"type": "input_text", "text": json.dumps(context, ensure_ascii=False)},
                        {"type": "input_image", "image_url": image_url, "detail": "high"},
                    ],
                },
            ],
            text_format=DecisionResponse,
        )
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"model_request_failed:{type(exc).__name__}")
    parsed = response.output_parsed
    if parsed is None:
        raise HTTPException(status_code=502, detail="model_returned_no_structured_decision")
    if parsed.requestId != payload.requestId or parsed.action.basedOnFrameId != frame_id:
        raise HTTPException(status_code=502, detail="model_response_context_mismatch")
    if parsed.action.type not in payload.allowedActions:
        raise HTTPException(status_code=502, detail="model_returned_disallowed_action")
    return parsed

