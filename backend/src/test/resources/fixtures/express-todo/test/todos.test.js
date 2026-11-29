const request = require("supertest");
const { createApp } = require("../src/app");

describe("todos API", () => {
  it("creates and lists todos", async () => {
    const app = createApp();
    await request(app).post("/api/todos").send({ title: "Write tests" }).expect(201);
    const res = await request(app).get("/api/todos").expect(200);
    expect(res.body).toHaveLength(1);
  });
});
