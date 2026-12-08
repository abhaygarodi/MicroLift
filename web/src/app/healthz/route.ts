/** Liveness check for the container and the load balancer: the server is up and answering. */
export function GET() {
  return Response.json({ status: "UP" }, { headers: { "Cache-Control": "no-store" } });
}
