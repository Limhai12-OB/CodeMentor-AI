/** Calls the backend greeting endpoint. */
export async function fetchGreeting(name: string): Promise<string> {
  const res = await fetch(`/api/greetings?name=${encodeURIComponent(name)}`);
  return res.text();
}
