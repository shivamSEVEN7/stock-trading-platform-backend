# Tradely User Service - Authentication System

## Overview

This Spring Boot 4.1.1 (Java 17) microservice handles authentication and authorization for the Tradely stock trading platform. It implements JWT-based authentication with refresh token rotation, featuring a **30-second grace period** for handling network failures and concurrent requests.

---

## Architecture

### Core Components

| Component | Responsibility |
|-----------|----------------|
| `AuthController` | REST endpoints: `/register`, `/login`, `/refresh`, `/logout` |
| `AuthService` | Business logic: registration, login, token refresh, logout |
| `RefreshTokenService` | Token rotation, grace retry, replay attack detection |
| `RefreshTokenRepository` | DB operations with pessimistic locking |
| `AesEncryptionService` | AES-256-GCM encryption for Redis grace memos |
| `HmacService` | HMAC-SHA256 hashing for refresh tokens |
| `JwtUtil` | RS256 JWT access token generation/validation |

### Data Flow

```
┌─────────────┐     POST /login      ┌─────────────┐
│   Browser   │ ──────────────────▶  │  User API   │
└─────────────┘   {user, pass}       └──────┬──────┘
       │                                    │
       │  200 OK + Set-Cookie (refreshToken,│
       │  sessionId) + accessToken in body  │
       ◀────────────────────────────────────┘
       │
       │  GET /protected + Authorization: Bearer <token>
       ├──────────────────────────────────────────▶
       │                                    401 if expired
       │                                    │
       │  POST /refresh (auto, cookies sent) │
       ├────────────────────────────────────▶
       │  200 OK + NEW Set-Cookie + new JWT  │
       ◀────────────────────────────────────┘
       │
       │  POST /logout (cookies sent)        │
       ├────────────────────────────────────▶
       │  200 OK + Clear Cookies             │
       ◀────────────────────────────────────┘
```

---

## Token System

### Access Token (JWT)
- **Algorithm**: RS256 (RSA 2048-bit keys)
- **Expiry**: 15 minutes (900 seconds)
- **Payload**: `userId`, `username`, `role` (USER/ADMIN)
- **Storage**: Browser memory (localStorage/sessionStorage)
- **Transmission**: `Authorization: Bearer <token>` header

### Refresh Token
- **Format**: 32-byte cryptographically secure random (hex encoded)
- **Storage in DB**: HMAC-SHA256 hash only (never raw token)
- **Cookie**: `HttpOnly`, `Secure`, `SameSite=Lax`, path `/`
- **Expiry**: 
  - Remember me: 30 days (2,592,000 seconds)
  - Session: 1 day (86,400 seconds)

### Session ID
- **Format**: UUID
- **Cookie**: `HttpOnly`, `Secure`, `SameSite=Lax`
- **Purpose**: Track device sessions, bind refresh tokens

---

## Refresh Token Rotation with Grace Period

### The Problem

When a client's network request fails after the server rotates the token but before the client receives the new token, the client retries with the **old token (RT1)**. Without a grace period, this would be treated as token reuse (replay attack).

### The Solution: 30-Second Grace Period

```
Time ──────────────────────────────────────────────────────────▶

Request A (wins)          Request B (loses/arrives late)
     │                        │
     ▼                        ▼
┌─────────┐              ┌─────────┐
│ Acquire │              │  Block  │
│ DB lock │              │ on lock │
└────┬────┘              └────┬────┘
     │                        │
     ▼                        ▼
┌─────────┐              ┌─────────┐
│Generate │              │   Wait  │
│  RT2    │              │         │
└────┬────┘              └────┬────┘
     │                        │
     ▼                        ▼
┌─────────┐              ┌─────────┐
│Mark RT1 │              │  Acquire│
│ used    │              │  lock   │
└────┬────┘              └────┬────┘
     │                        │
     ▼                        ▼
┌─────────┐              ┌─────────┐
│Store in │              │See RT1  │
│ Redis   │              │ used=1  │
└────┬────┘              └────┬────┘
     │                        │
     ▼                        ▼
┌─────────┐              ┌─────────┐
│ Commit  │              │ Read    │
│         │              │ Redis   │
└────┬────┘              └────┬────┘
     │                        │
     ▼                        ▼
  Returns RT2            Returns RT2
  (same RT2 to both!)
```

### Detailed Flow (Process.txt Specification)

#### Step 1: Hashing
```
raw_token ──HMAC-SHA256(secret)──▶ hash
```
Store only hash in database.

#### Step 2: Encryption (Grace Memo)
```
raw_RT2 ──AES-256-GCM(key, IV, AAD=sessionId)──▶ encrypted_RT2
```
- Fixed 32-byte secret (from config)
- Random 12-byte IV per encryption (prepended to ciphertext)
- Session ID as Additional Authenticated Data (AAD)

#### Step 3: Login
```
POST /login → Generate RT1 → Store hash(active) → Return RT1 (cookie)
```

#### Step 4: Normal Rotation (RT1 → RT2)
```
1. Acquire pessimistic lock on RT1 row (SELECT ... FOR UPDATE)
2. Verify RT1: exists, not revoked, not expired, not used
3. Generate RT2 (32-byte secure random)
4. Insert RT2 row (used=false)
5. Update RT1: used=true, rotated_at=now, replaced_by=RT2
6. Store grace memo: Redis key="grace:{hash(RT1)}", value=encrypted_RT2, TTL=30s
7. Commit transaction
8. Return RT2
```

#### Step 5: Grace Retry (Client retries with RT1 within 30s)
```
1. Find RT1 (already used, rotated_at within 30s)
2. Read Redis: key="grace:{hash(RT1)}"
3. Decrypt with sessionId AAD → get raw RT2
4. Return RT2 (NO new rotation, NO new token created)
5. Retry up to 5×50ms if Redis not ready yet
```

#### Step 6: Redis Missing / Decryption Failed (within grace window)
```
→ Revoke ALL tokens for session
→ Return 401
```

#### Step 7: Grace Period Expired (>30s since rotation)
```
→ Revoke ALL tokens for session
→ Return 401 (replay attack)
```

#### Step 8: Token Not Found / Revoked / Expired
```
→ Return 401 (generic message)
```

---

## Concurrency Control

### Pessimistic Locking (Database Level)

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT rt FROM RefreshToken rt WHERE rt.hashedRefreshToken = :hash AND rt.revoked = false AND rt.expiry > :now")
Optional<RefreshToken> findByHashWithLock(...);
```

- **PostgreSQL**: `SELECT ... FOR UPDATE` locks the row
- **Request A** acquires lock, proceeds with rotation
- **Request B** blocks until A commits
- After commit, B sees `used=true`, takes grace path

### Why Not Optimistic Locking?

| Aspect | Pessimistic (Used) | Optimistic |
|--------|-------------------|------------|
| Orphan tokens | Impossible | Possible (both create RT2/RT3) |
| Complexity | Low (DB handles) | High (retry logic, cleanup) |
| Latency | Slight wait | Retry overhead |
| Correctness | Guaranteed | Race conditions possible |

---

## Redis Grace Memo Design

### Key Structure
```
Key:   grace:{hash(RT1)}          // Plain HMAC hash, not encrypted
Value: AES-256-GCM(raw_RT2)       // IV (12B) + ciphertext + authTag (16B)
TTL:   30 seconds
```

### Why This Design?
- **Key = hash(RT1)**: Deterministic, no per-request secrets needed
- **AAD = sessionId**: Binds grace memo to session, prevents cross-session attacks
- **No meta key**: Session ID available from token lookup, no extra Redis read

### Encryption Details (AesEncryptionService)
```java
// Encrypt
byte[] iv = new byte[12];
SecureRandom.nextBytes(iv);
Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
cipher.init(ENCRYPT_MODE, secretKey, new GCMParameterSpec(128, iv));
cipher.updateAAD(sessionId.getBytes(UTF_8));  // AAD = sessionId
byte[] ciphertext = cipher.doFinal(plaintext.getBytes(UTF_8));
// Output: Base64URL(IV + ciphertext)

// Decrypt
cipher.init(DECRYPT_MODE, secretKey, new GCMParameterSpec(128, iv));
cipher.updateAAD(sessionId.getBytes(UTF_8));
byte[] plaintext = cipher.doFinal(ciphertext);
```

---

## API Endpoints

### Public Endpoints

#### `POST /api/auth/register`
```json
Request:
{
  "username": "johndoe",
  "firstName": "John",
  "lastName": "Doe",
  "dateOfBirth": "1990-01-15",
  "email": "john@example.com",
  "phone": "9876543210",
  "password": "SecurePass123"
}

Response (201):
{
  "success": true,
  "message": "Registration successful",
  "data": {
    "userId": "uuid",
    "username": "johndoe",
    "email": "john@example.com"
  }
}
```

#### `POST /api/auth/login`
```json
Request:
{
  "identifier": "johndoe",    // username OR email OR phone
  "password": "SecurePass123",
  "rememberMe": true
}

Response (200):
Headers:
  Set-Cookie: refreshToken=<hash>; HttpOnly; Secure; Path=/; Max-Age=2592000; SameSite=Lax
  Set-Cookie: sessionId=<uuid>; HttpOnly; Secure; Path=/; Max-Age=2592000; SameSite=Lax

Body:
{
  "success": true,
  "message": "Login successful",
  "data": {
    "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 900,
    "userId": "uuid",
    "username": "johndoe",
    "sessions": [...]
  }
}
```

### Protected Endpoints (Require Valid Access Token)

#### `POST /api/auth/refresh`
```http
Cookie: refreshToken=<hash>; sessionId=<uuid>

Response (200):
Headers:
  Set-Cookie: refreshToken=<new_hash>; HttpOnly; Secure; Path=/; Max-Age=2592000; SameSite=Lax
  Set-Cookie: sessionId=<uuid>; HttpOnly; Secure; Path=/; Max-Age=2592000; SameSite=Lax

Body:
{
  "success": true,
  "message": "Token refreshed",
  "data": {
    "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 900,
    "userId": "uuid",
    "username": "johndoe",
    "sessions": []
  }
}
```

**Errors:**
| Status | Code | Meaning |
|--------|------|---------|
| 401 | `INVALID_TOKEN` | Missing/invalid/expired cookies |
| 401 | `INVALID_TOKEN` | Grace period expired / replay attack |
| 500 | `INTERNAL_ERROR` | Server error |

#### `POST /api/auth/logout`
```http
Cookie: sessionId=<uuid>

Response (200):
Headers:
  Set-Cookie: refreshToken=; Max-Age=0; ...
  Set-Cookie: sessionId=; Max-Age=0; ...

Body:
{
  "success": true,
  "message": "Logged out successfully"
}
```

---

## Database Schema

### `refresh_token` Table
```sql
CREATE TABLE refresh_token (
    refresh_token_id     BIGSERIAL PRIMARY KEY,
    hashed_refresh_token CHAR(64)     NOT NULL UNIQUE,  -- HMAC-SHA256 = 64 hex chars
    expiry               TIMESTAMPTZ  NOT NULL,
    user_id              VARCHAR(36)  NOT NULL REFERENCES users(user_id),
    session_id           VARCHAR(36)  NOT NULL REFERENCES sessions(session_id),
    rotated_at           TIMESTAMPTZ,
    replaced_by_id       BIGINT       REFERENCES refresh_token(refresh_token_id),
    revoked              BOOLEAN      NOT NULL DEFAULT false,
    revoked_at           TIMESTAMPTZ,
    used                 BOOLEAN      NOT NULL DEFAULT false,
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_refresh_token_user    ON refresh_token(user_id);
CREATE INDEX idx_refresh_token_session ON refresh_token(session_id);
```

### Key Fields
| Field | Purpose |
|-------|---------|
| `hashed_refresh_token` | HMAC-SHA256 of raw token (unique) |
| `used` | True after rotation (prevents reuse) |
| `rotated_at` | Timestamp of rotation (grace period check) |
| `replaced_by_id` | FK to new token (RT2) for grace retry |
| `revoked` | True on logout / replay attack |
| `revoked_at` | Timestamp of revocation |

---

## Security Features

### 1. Token Binding
- Refresh tokens bound to **session ID** (device + IP)
- Grace memo encrypted with **session ID as AAD**
- Prevents token theft across devices

### 2. Replay Attack Detection
- Second use of rotated token within 30s → grace retry (OK)
- Second use after 30s → **revoke entire session**
- Second use of revoked/expired token → **revoke entire session**

### 3. Secure Cookies
```http
Set-Cookie: refreshToken=...; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=...
Set-Cookie: sessionId=...; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=...
```
- `HttpOnly`: Inaccessible to JavaScript (XSS protection)
- `Secure`: HTTPS only in production
- `SameSite=Lax`: CSRF protection for navigation

### 4. Generic Error Messages
All 401 responses return identical message:
```json
{
  "success": false,
  "message": "Invalid or expired refresh token",
  "error": { "code": "INVALID_TOKEN", "status": 401 }
}
```
Prevents attacker from distinguishing between token states.

### 5. No Raw Token Logging
- Only hashes logged (debug level)
- Secrets never in logs

---

## Configuration

### `application-dev.yml`
```yaml
jwt:
  private-key-path: file:keys/private.pem
  public-key-path: file:keys/public.pem
  access-expiry: 900                    # 15 minutes

hmac:
  secret: ${HMAC_SECRET:...}            # HMAC-SHA256 secret

aes:
  secret: ${AES_SECRET:...}             # 32-byte AES-256-GCM secret

refresh-token:
  expiry-long: 2592000                  # 30 days (remember me)
  expiry-short: 86400                   # 1 day (session)
  grace-period-seconds: 30              # Grace window

server:
  port: 8082
```

### Key Generation
```bash
# RSA keys for JWT (RS256)
openssl genrsa -out keys/private.pem 2048
openssl rsa -in keys/private.pem -pubout -out keys/public.pem

# HMAC secret (64+ chars recommended)
openssl rand -base64 48

# AES secret (32 bytes = 256 bits)
openssl rand -base64 32
```

---

## Testing

### Double Refresh Test (Concurrency)
```javascript
// Frontend test - fires two parallel requests with same RT1
const results = await Promise.allSettled([rawRefresh(), rawRefresh()]);
// Expected: Both succeed, return SAME RT2, only ONE new token in DB
```

### Expected Results
| Scenario | DB Tokens | Redis | Response |
|----------|-----------|-------|----------|
| First rotation | RT1(used), RT2 | grace:hash(RT1)=RT2 | RT2 |
| Concurrent 2nd request | RT1(used), RT2 | grace:hash(RT1)=RT2 | RT2 (same) |
| Grace retry (<30s) | RT1(used), RT2 | grace:hash(RT1)=RT2 | RT2 (same) |
| Replay (>30s) | All revoked | Deleted | 401 |
| Logout | All revoked | Deleted | 200 |

### Unit Tests
- `RefreshTokenServiceTest`: 12 tests (rotation, grace, replay, concurrency)
- `AuthServiceTest`: 9 tests (register, login, refresh, logout)
- `AuthControllerTest`: 9 tests (HTTP layer, cookies, errors)

Run: `./mvnw test`

---

## Frontend Integration

### Axios Interceptor Pattern
```javascript
const api = axios.create({
  baseURL: 'http://localhost:8082/api/auth',
  withCredentials: true  // CRITICAL: sends HttpOnly cookies
});

// Auto-refresh on 401
api.interceptors.response.use(
  res => res,
  async error => {
    if (error.response?.status === 401 && !error.config._retry) {
      error.config._retry = true;
      try {
        await api.post('/refresh');
        return api(error.config);
      } catch (e) {
        // Clear token, redirect to login
        localStorage.removeItem('accessToken');
        window.location.href = '/login';
      }
    }
    return Promise.reject(error);
  }
);
```

### Key Points for Frontend
1. **Always use `withCredentials: true`** for cookie transmission
2. **Store only access token** in memory/localStorage (15 min life)
3. **Never store refresh token** - it's in HttpOnly cookie
4. **Handle 401 on `/refresh`** → clear token → redirect to login
5. **HTTPS required in production** (cookies have `Secure` flag)

---

## Monitoring & Debugging

### Key Logs
```
DEBUG - Attempting conditional UPDATE for token
DEBUG - Conditional UPDATE result: 1 (1=won, 0=lost)
INFO  - Refresh token rotated successfully for session {sessionId}
INFO  - Grace retry handled for session {sessionId}
WARN  - Revoked all tokens for session {sessionId} (replay attack or logout)
```

### Redis Keys
```
grace:{hash} → encrypted_RT2 (TTL: 30s)
```

### Health Checks
- PostgreSQL: `refresh_token` table accessibility
- Redis: `SET/GET` operations
- Kafka: `user.registered` topic publishing

---

## Troubleshooting

### "Token already used" on legitimate requests
- Check clock sync between servers (grace period uses server time)
- Verify Redis connectivity (grace memo not stored)
- Check for proxy/CDN stripping cookies

### Double tokens in DB
- Indicates race condition not handled
- Verify `@Lock(PESSIMISTIC_WRITE)` on repository method
- Check transaction boundaries

### Redis connection errors
- Grace memo storage failure rolls back PostgreSQL transaction
- Check Redis host/port, firewall, TLS config

---

## Future Enhancements

- [ ] Device fingerprinting for stronger session binding
- [ ] Refresh token family tracking (detect token theft)
- [ ] Metrics: rotation rate, grace retries, replay attacks
- [ ] Admin endpoint to view active sessions per user
- [ ] Configurable grace period per client type

---

## Summary

This authentication system provides:
- ✅ **Secure JWT (RS256) + HttpOnly cookie refresh tokens**
- ✅ **Automatic token rotation** with 30-second grace period
- ✅ **Concurrency-safe** via PostgreSQL pessimistic locking
- ✅ **Replay attack detection** with session revocation
- ✅ **Generic error messages** (no information leakage)
- ✅ **Clean separation** of concerns (controller → service → repository)
- ✅ **Comprehensive tests** covering all flows
- ✅ **Frontend-friendly** design with clear integration guide