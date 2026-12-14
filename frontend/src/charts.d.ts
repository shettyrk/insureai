declare module "recharts" {
  import type { ComponentType, ReactNode } from "react";
  type ChartProps = {
    children?: ReactNode;
    data?: unknown[];
    width?: number | string;
    height?: number | string;
    dataKey?: string;
    stroke?: string;
    fill?: string;
    type?: string;
  };
  const charts: Record<
    | "ResponsiveContainer"
    | "LineChart"
    | "Line"
    | "XAxis"
    | "YAxis"
    | "Tooltip",
    ComponentType<ChartProps>
  >;
  export default charts;
}
