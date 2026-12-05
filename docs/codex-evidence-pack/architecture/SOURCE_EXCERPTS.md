# Source excerpts

Exact excerpts from audited revision 7f62b6236829c62359d5548a16758a0d9d20d385.

## backend/rescuemesh/main.py · line 100

    @app.get("/health/live", response_model=Health, operation_id="checkLiveness")
    def check_liveness() -> Health:
        return Health(status="live")



## backend/rescuemesh/sos.py · line 325

    @router.post("/sos", operation_id="submitSos")
    def submit_sos(envelope: Envelope, gateway: Gateway, config: Credentials, keys: Keys, db: Database) -> Receipt:
        with db.begin() as conn:
            return ingest(conn, envelope, gateway, config, keys).receipt


## backend/rescuemesh/incident_queries.py · line 312

    @router.get("/devices/me/sos/{messageId}", operation_id="getOriginStatus")
    def origin_status(messageId: UUID, gateway: Gateway, db: Database, response: Response) -> OriginStatus:
        device_id, realm_id, _ = gateway
        with db.begin() as conn:
            device = conn.execute(

## dashboard_web/src/api.ts · line 49

    export const operatorSession = (signal: AbortSignal) => get<Session>('/v1/operators/me', signal)

    export async function signInLocal(email: string, password: string, newPassword?: string) {
      await request('/auth/local/login', {
        method: 'POST',
