/** 与原生通信的消息。浏览器预览时没有原生端，消息只打印到控制台。 */
export interface Settings {
  theme: 'white' | 'paper' | 'dark'
  fontSize: number
  lineHeight: number
  margin: number
  remoteImages: boolean
}

export interface OpenMessage {
  t: 'open'
  /** 每次打开都不同，用来丢弃过期的消息。 */
  token: number
  url: string
  position: unknown
  hash: string | null
  next: string | null
  settings: Settings
}

export type Incoming = OpenMessage | { t: 'settings'; settings: Settings } | { t: 'goto'; id: string } | { t: 'closeViewer' }

export type Outgoing =
  | { t: 'ready' }
  | { t: 'opened'; token: number; percent: number; toc: { id: string; level: number; text: string }[] }
  | { t: 'position'; token: number; position: unknown; percent: number }
  | { t: 'finished'; token: number }
  | { t: 'doc'; path: string; hash: string }
  | { t: 'external'; url: string }
  | { t: 'next' }
  | { t: 'tap' }
  | { t: 'copy'; text: string }
  /** 查看器打开时，返回键先关闭它。 */
  | { t: 'viewer'; open: boolean }
  | { t: 'error'; token: number; message: string }

interface NativeBridge {
  postMessage(message: string): void
  onmessage: ((event: { data: string }) => void) | null
}

const native = (window as unknown as { MoriBridge?: NativeBridge }).MoriBridge

export const hasNative = native !== undefined

export function send(message: Outgoing) {
  if (native) native.postMessage(JSON.stringify(message))
  else console.debug('[原生]', message)
}

export function listen(handler: (message: Incoming) => void) {
  if (native) native.onmessage = (event) => handler(JSON.parse(event.data) as Incoming)
}
