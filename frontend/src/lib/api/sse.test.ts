import { describe, expect, it } from "vitest";
import { readSse, SseParser, type SseEvent } from "./sse";

describe("SseParser", () => {
  it("parses named events with JSON data", () => {
    const events = new SseParser().push('event:progress\ndata:{"progress":0.5}\n\n');
    expect(events).toEqual([{ event: "progress", data: '{"progress":0.5}', id: undefined }]);
  });

  it("handles chunks split anywhere, including inside CRLF", () => {
    const parser = new SseParser();
    const input = 'event: delta\r\ndata: {"text":"Hel"}\r\n\r\nevent: done\r\ndata: {}\r\n\r\n';
    const events: SseEvent[] = [];
    for (const ch of input) events.push(...parser.push(ch));
    expect(events.map((e) => e.event)).toEqual(["delta", "done"]);
    expect(events[0].data).toBe('{"text":"Hel"}');
  });

  it("ignores heartbeat comments and joins multi-line data", () => {
    const events = new SseParser().push(": hb\n\ndata: line1\ndata: line2\n\n");
    expect(events).toEqual([{ event: "message", data: "line1\nline2", id: undefined }]);
  });

  it("reads a whole stream, flushing the final event", async () => {
    const encoder = new TextEncoder();
    const body = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode("event:progress\ndata:1\n\nevent:compl"));
        controller.enqueue(encoder.encode("eted\ndata:2"));
        controller.close();
      },
    });
    const seen: SseEvent[] = [];
    await readSse(body, (e) => seen.push(e));
    expect(seen.map((e) => [e.event, e.data])).toEqual([
      ["progress", "1"],
      ["completed", "2"],
    ]);
  });
});
