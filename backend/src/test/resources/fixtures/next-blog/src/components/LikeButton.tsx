"use client";

import { useLikes } from "@/hooks/useLikes";

export function LikeButton({ slug }: { slug: string }) {
  const { likes, like } = useLikes(slug);
  return (
    <button type="button" onClick={like}>
      ♥ {likes}
    </button>
  );
}
