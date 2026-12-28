# Cloud Agent Gateway (prototype)

This service is the server-side bridge between the Android app and a vision-capable model. It is intentionally separate from the APK.

## Setup

```bash
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export OPENAI_API_KEY='server-side-secret'
export AGENT_GATEWAY_BEARER_TOKEN='long-random-session-token'
export AGENT_MODEL='gpt-6.3-astra'
uvicorn app:app --host 0.0.0.0 --port 8000
```

Put the service behind HTTPS before connecting a phone. Never put `OPENAI_API_KEY` in Android resources, source code, build config, or the APK. The app receives only a session token and calls `POST /v1/agent/decide`.

## Contract

- Accepts only `productId=jcc_cn`, `region=CN`, `setId=19`, `locale=zh_CN`.
- Receives the current screenshot as a Base64 JPEG/PNG data URL source, structured state, allowed actions, patch label, and up to 30 match-memory entries.
- Uses the OpenAI Responses API with image input and Pydantic Structured Outputs; it returns one typed action, summary, uncertainty list, and fresh-observation flag.
- Validates request/frame identity and allowed action membership before returning.
- Android remains responsible for game-specific action preconditions, execution, and post-action verification. Model output is not proof that an action succeeded.

## Important limitations

- Prototype only: no persistent match database, user account system, quotas, abuse controls, production deployment, or billing controls yet.
- The `AGENT_GATEWAY_BEARER_TOKEN` is a simple shared-token prototype. Replace it with per-user short-lived sessions before wider distribution.
- Model output may still be strategically wrong. Android must keep its fail-closed action gate and stop on uncertainty.
- The selected model is configurable; confirm current model availability and API account access before deployment.