import { useEffect, useState } from "react";

/** Like count of a post, kept in local storage. */
export function useLikes(slug: string) {
  const [likes, setLikes] = useState(0);

  useEffect(() => {
    setLikes(Number(window.localStorage.getItem(`likes:${slug}`) ?? 0));
  }, [slug]);

  function like() {
    const next = likes + 1;
    window.localStorage.setItem(`likes:${slug}`, String(next));
    setLikes(next);
  }

  return { likes, like };
}
