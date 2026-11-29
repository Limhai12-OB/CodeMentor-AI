import { createPost, getPosts } from "@/lib/db";

export async function GET() {
  return Response.json(await getPosts());
}

export async function POST(request: Request) {
  const body = await request.json();
  if (!body.slug || !body.title) {
    return Response.json({ error: "slug and title are required" }, { status: 400 });
  }
  return Response.json(await createPost(body), { status: 201 });
}
