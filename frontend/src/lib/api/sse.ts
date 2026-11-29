/**
 * Server-Sent Events parsing (FRONTEND_ARCHITECTURE.md §8). Streaming endpoints are POSTs with
 * custom headers, so we read `fetch` bodies instead of using EventSource. The parser is
 * incremental: chunks may split lines, fields or events anywhere.
 */

export interface SseEvent {
  /** Event name; "message" when the server sent no `event:` field. */
  event: string;
  data: string;
  id?: string;
}

export class SseParser {
  private buffer = "";
  private eventName = "";
  private dataLines: string[] = [];
  private lastId?: string;

  /** Feeds a chunk of text; returns the events completed by it (comments/heartbeats ignored). */
  push(chunk: string): SseEvent[] {
    this.buffer += chunk;
    const events: SseEvent[] = [];
    let newline: number;
    while ((newline = this.nextLineBreak()) >= 0) {
      let line = this.buffer.slice(0, newline);
      const skip = this.buffer[newline] === "\r" && this.buffer[newline + 1] === "\n" ? 2 : 1;
      this.buffer = this.buffer.slice(newline + skip);
      if (line.endsWith("\r")) line = line.slice(0, -1);
      if (line === "") {
        if (this.dataLines.length > 0 || this.eventName) {
          events.push({
            event: this.eventName || "message",
            data: this.dataLines.join("\n"),
            id: this.lastId,
          });
        }
        this.eventName = "";
        this.dataLines = [];
        continue;
      }
      if (line.startsWith(":")) continue; // comment / heartbeat
      const colon = line.indexOf(":");
      const field = colon === -1 ? line : line.slice(0, colon);
      let value = colon === -1 ? "" : line.slice(colon + 1);
      if (value.startsWith(" ")) value = value.slice(1);
      if (field === "event") this.eventName = value;
      else if (field === "data") this.dataLines.push(value);
      else if (field === "id") this.lastId = value;
    }
    return events;
  }

  private nextLineBreak(): number {
    const n = this.buffer.indexOf("\n");
    const r = this.buffer.indexOf("\r");
    if (r >= 0 && (n < 0 || r < n)) {
      // a lone trailing \r may be followed by \n in the next chunk
      return r === this.buffer.length - 1 ? -1 : r;
    }
    return n;
  }
}

/** Reads an SSE response body and invokes `onEvent` for each event until the stream ends. */
export async function readSse(
  body: ReadableStream<Uint8Array>,
  onEvent: (event: SseEvent) => void,
): Promise<void> {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  const parser = new SseParser();
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    for (const event of parser.push(decoder.decode(value, { stream: true }))) onEvent(event);
  }
  for (const event of parser.push(decoder.decode() + "\n\n")) onEvent(event);
}
