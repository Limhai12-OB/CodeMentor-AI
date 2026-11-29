import { useState } from "react";
import { Button } from "@mono/ui";
import { fetchGreeting } from "api/client";

export function App() {
  const [greeting, setGreeting] = useState("");
  return (
    <main>
      <Button onClick={async () => setGreeting(await fetchGreeting("monorepo"))}>Greet</Button>
      <p>{greeting}</p>
    </main>
  );
}
