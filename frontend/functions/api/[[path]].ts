// Every request to /api/* on the Pages site goes through here (and only those: see public/_routes.json).
import { proxy, type ProxyEnv } from "../../proxy/apiProxy";

export const onRequest = (context: { request: Request; env: ProxyEnv }): Promise<Response> =>
  proxy(context.request, context.env);
