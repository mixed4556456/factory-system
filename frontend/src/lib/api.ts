/**
 * API 客户端：统一后端地址、错误映射与 requestId。
 *
 * 约定（docs/api-contract.md）：
 * - 后端统一错误格式 {"error":{"code","message"},"requestId"}；
 * - 前端必须区分：加载中 / 空 / 失败 / 成功 / 结果未知；
 * - 未确认写入（超时、网络中断）不得当作成功，也不得当作明确失败；
 * - 关键写操作（M 阶段为到货、库存等）需携带稳定的幂等键：同一次业务意图
 *   在重试时复用同一个键，不能每次重试都生成新键。
 */

const API_BASE = '/api/v1'

export interface ApiError {
  code: string
  message: string
  requestId: string
  /** true 表示请求已发出但结果未知（网络中断/超时），禁止按成功或失败处理 */
  unknown: boolean
}

export class ApiClientError extends Error implements ApiError {
  code: string
  requestId: string
  unknown: boolean

  constructor(err: ApiError) {
    super(err.message)
    this.code = err.code
    this.requestId = err.requestId
    this.unknown = err.unknown
  }
}

async function parseError(response: Response): Promise<ApiClientError> {
  try {
    const body = await response.json()
    const err = body?.error ?? {}
    return new ApiClientError({
      code: err.code ?? 'UNKNOWN',
      message: err.message ?? `请求失败（HTTP ${response.status}）`,
      requestId: body?.requestId ?? '-',
      unknown: false
    })
  } catch {
    return new ApiClientError({
      code: 'UNKNOWN',
      message: `请求失败（HTTP ${response.status}）`,
      requestId: '-',
      unknown: false
    })
  }
}

export async function apiRequest<T>(
  path: string,
  options: RequestInit & { idempotencyKey?: string } = {}
): Promise<T> {
  const { idempotencyKey, headers, ...rest } = options
  let response: Response
  try {
    response = await fetch(`${API_BASE}${path}`, {
      ...rest,
      headers: {
        'Content-Type': 'application/json',
        ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}),
        ...(headers ?? {})
      }
    })
  } catch {
    // 网络层失败：结果未知，调用方必须显示"结果未知"而不是成功/明确失败
    throw new ApiClientError({
      code: 'NETWORK_UNKNOWN',
      message: '网络异常，提交结果未知，请勿重复提交新请求',
      requestId: '-',
      unknown: true
    })
  }
  if (!response.ok) {
    throw await parseError(response)
  }
  return (await response.json()) as T
}

export function checkHealth(): Promise<{ status: string }> {
  return apiRequest('/health')
}

export function checkReady(): Promise<{ status: string; database: string }> {
  return apiRequest('/ready')
}

// ---- 认证（R01）----

export interface Actor {
  userId: string
  username: string
  role: string
}

export function login(username: string, password: string): Promise<{ user: Actor }> {
  return apiRequest('/auth/login', {
    method: 'POST',
    body: JSON.stringify({ username, password }),
    credentials: 'include'
  })
}

export function logout(): Promise<{ ok: boolean }> {
  return apiRequest('/auth/logout', {
    method: 'POST',
    credentials: 'include'
  })
}

/** 会话过期/未登录时抛出 ApiClientError（code=UNAUTHENTICATED） */
export function me(): Promise<{ user: Actor }> {
  return apiRequest('/auth/me', { credentials: 'include' })
}
