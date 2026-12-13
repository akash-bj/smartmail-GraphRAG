let token = '',
  header = 'X-CSRF-TOKEN'
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message)
  }
}
const parse = (source: string) =>
  new DOMParser().parseFromString(source, 'text/html')
export function readPage(source: string) {
  const doc = parse(source)
  const value =
    doc.querySelector<HTMLMetaElement>('meta[name="_csrf"]')?.content ||
    doc.querySelector<HTMLInputElement>('input[name="_csrf"]')?.value
  if (value) {
    token = value
    header =
      doc.querySelector<HTMLMetaElement>('meta[name="_csrf_header"]')
        ?.content || 'X-CSRF-TOKEN'
  }
  return doc
}
async function csrf() {
  const cookie = document.cookie
    .split('; ')
    .find((value) => value.startsWith('XSRF-TOKEN='))
  if (cookie)
    return { value: decodeURIComponent(cookie.slice(11)), name: 'X-XSRF-TOKEN' }
  if (!token)
    readPage(
      await (
        await fetch('/login', { credentials: 'include', cache: 'no-store' })
      ).text(),
    )
  if (!token)
    throw new Error(
      'Could not obtain a sign-in token. Check the Spring Boot connection.',
    )
  return { value: token, name: header }
}
function expired(): never {
  token = ''
  window.dispatchEvent(new Event('session-expired'))
  throw new ApiError(401, 'Sign in to open your workspace.')
}
export async function request(
  path: string,
  init: RequestInit = {},
  retry = true,
): Promise<Response> {
  const headers = new Headers(init.headers)
  const mutation = !['GET', 'HEAD'].includes(
    (init.method || 'GET').toUpperCase(),
  )
  if (mutation) {
    const t = await csrf()
    headers.set('X-XSRF-TOKEN', t.value)
    headers.set(t.name, t.value)
  }
  const response = await fetch(path, {
    ...init,
    headers,
    credentials: 'include',
    cache: 'no-store',
  })
  if (response.status === 401 || new URL(response.url).pathname === '/login')
    expired()
  if (response.status === 403) {
    const check = await fetch('/mailbox', {
      credentials: 'include',
      cache: 'no-store',
    })
    if (
      check.status === 401 ||
      check.status === 403 ||
      new URL(check.url).pathname === '/login'
    )
      expired()
    if (check.ok && mutation && retry) {
      readPage(await check.text())
      return request(path, init, false)
    }
  }
  if (!response.ok) {
    if (response.headers.get('content-type')?.includes('application/problem+json')) {
      const problem = await response.json().catch(() => null)
      if (typeof problem?.detail === 'string' && problem.detail)
        throw new ApiError(response.status, problem.detail)
    }
    const errors: Record<number, string> = {
      429: 'Rate limit reached. Please try again shortly.',
      502: 'The upstream service could not complete the request. Please try again.',
      403: 'Access denied.',
      404: 'This item could not be found.',
      409: 'Availability changed. Review the updated slot.',
      422: 'No dated meeting proposal in this email.',
      503: 'The knowledge graph is unavailable.',
    }
    throw new ApiError(
      response.status,
      errors[response.status] ||
        'Request failed (' +
          response.status +
          '). Check the backend connection.',
    )
  }
  return response
}
export const json = async <T>(path: string, init?: RequestInit): Promise<T> =>
  (await request(path, init)).json()
export async function login(username: string, password: string) {
  token = ''
  const t = await csrf()
  const result = await fetch('/login', {
    method: 'POST',
    credentials: 'include',
    headers: { [t.name]: t.value, 'X-XSRF-TOKEN': t.value },
    body: new URLSearchParams({ username, password, _csrf: t.value }),
  })
  token = ''
  if (new URL(result.url).pathname === '/login')
    throw new Error('Sign-in failed. Check your username and password.')
  // Spring can send a newly authenticated user to the last protected API request.
  // Its own service error (e.g. an offline graph) is independent of sign-in.
  if (!result.ok) {
    const mailbox = await fetch('/mailbox', {
      credentials: 'include',
      cache: 'no-store',
    })
    if (!mailbox.ok || new URL(mailbox.url).pathname === '/login')
      throw new Error('Could not open the mailbox after sign-in.')
    readPage(await mailbox.text())
  }
}
export const message = (error: unknown) =>
  error instanceof Error ? error.message : 'The request failed.'
