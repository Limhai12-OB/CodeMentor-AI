/** Client-side checks before an upload (S2): the server re-validates everything. */

export const MAX_UPLOAD_BYTES = 200 * 1024 * 1024;

export function validateZipFile(file: File): string | null {
  if (!file.name.toLowerCase().endsWith(".zip")) {
    return "Choose a .zip file. Other archive formats aren't supported.";
  }
  if (file.size === 0) return "This file is empty.";
  if (file.size > MAX_UPLOAD_BYTES) {
    return `This archive is ${(file.size / 1024 / 1024).toFixed(0)} MB. The limit is 200 MB: remove build output and dependencies (node_modules, target) and try again.`;
  }
  return null;
}

/** SHA-256 of a file (hex) for duplicate detection before upload (FR-020). */
export async function sha256Hex(file: Blob): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", await file.arrayBuffer());
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

/** Mirrors the backend's syntactic GitHub URL check (format only; the server decides). */
export function githubUrlProblem(url: string): string | null {
  const trimmed = url.trim();
  if (!trimmed) return null;
  if (
    !/^https:\/\/github\.com\/[A-Za-z0-9][A-Za-z0-9-]{0,38}\/[A-Za-z0-9._-]{1,100}(\.git)?(\/tree\/[A-Za-z0-9._/-]{1,255})?\/?$/.test(
      trimmed,
    )
  ) {
    return "Use the form https://github.com/owner/repository (optionally /tree/branch).";
  }
  return null;
}

export interface UploadHandle {
  promise: Promise<{ status: number; body: unknown }>;
  abort: () => void;
}

/** Multipart upload with progress (XHR: fetch has no upload progress events). */
export function uploadZip(
  url: string,
  file: File,
  name: string | null,
  onProgress: (loaded: number, total: number) => void,
): UploadHandle {
  const xhr = new XMLHttpRequest();
  const promise = new Promise<{ status: number; body: unknown }>((resolve, reject) => {
    xhr.open("POST", url);
    xhr.setRequestHeader("X-CodeMentor-Client", "web");
    xhr.setRequestHeader("X-Correlation-Id", crypto.randomUUID());
    xhr.responseType = "text";
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) onProgress(e.loaded, e.total);
    };
    xhr.onload = () => {
      let body: unknown = null;
      try {
        body = xhr.responseText ? JSON.parse(xhr.responseText) : null;
      } catch {
        body = null;
      }
      resolve({ status: xhr.status, body });
    };
    xhr.onerror = () => reject(new Error("network"));
    xhr.onabort = () => reject(new DOMException("Upload cancelled", "AbortError"));
    const form = new FormData();
    form.append("file", file, file.name);
    if (name) form.append("name", name);
    xhr.send(form);
  });
  return { promise, abort: () => xhr.abort() };
}
