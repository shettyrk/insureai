import { Button } from "./components/ui/button";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { queries, message } from "./api";
export type Values = Record<string, string>;
export type Field = {
  name: string;
  label: string;
  type?: string;
  options?: string[];
  initial?: string;
  optional?: boolean;
};
export function field(
  name: string,
  label: string,
  type = "text",
  options?: string[],
): Field {
  return { name, label, type, options };
}
export function Form({
  title,
  fields,
  submit,
  button = "Save",
  after,
}: {
  title?: string;
  fields: Field[];
  submit: (v: Values) => Promise<unknown>;
  button?: string;
  after?: (v: any) => void;
}) {
  const {
    register,
    handleSubmit,
    formState: { isSubmitting },
  } = useForm<Values>();
  const [notice, setNotice] = useState(""),
    [error, setError] = useState("");
  return (
    <section className={title ? "card" : ""}>
      {title && <h2>{title}</h2>}
      <form
        className="form-grid"
        onSubmit={handleSubmit(async (v) => {
          setError("");
          setNotice("");
          try {
            const result = await submit(v);
            await queries.invalidateQueries();
            after?.(result);
            setNotice("Completed successfully.");
          } catch (e) {
            setError(message(e));
          }
        })}
      >
        {fields.map((f) => (
          <label
            key={f.name}
            className={"field " + (f.type === "area" ? "wide" : "")}
          >
            {f.label}
            {f.options ? (
              <select {...register(f.name)} required={!f.optional}>
                {f.options.map((o) => (
                  <option key={o}>{o}</option>
                ))}
              </select>
            ) : f.type === "area" ? (
              <textarea
                {...register(f.name)}
                required={!f.optional}
                defaultValue={f.initial}
              />
            ) : (
              <input
                type={f.type}
                {...register(f.name)}
                required={!f.optional}
                defaultValue={f.initial}
                step={f.type === "number" ? "any" : undefined}
                autoComplete={f.type === "password" ? "new-password" : "off"}
              />
            )}
          </label>
        ))}
        <div className="actions full-width">
          <Button type="submit" disabled={isSubmitting}>
            {isSubmitting ? "Working…" : button}
          </Button>
        </div>
        {error && (
          <div role="alert" className="alert full-width">
            {error}
          </div>
        )}
        {notice && <small role="status">{notice}</small>}
      </form>
    </section>
  );
}
export function Data({ value }: { value: unknown }) {
  if (value == null) return <p className="empty">No records yet.</p>;
  if (Array.isArray(value))
    return (
      <>
        {value.map((v, i) => (
          <Data key={i} value={v} />
        ))}
      </>
    );
  if (typeof value === "object")
    return (
      <dl className="data-list">
        {Object.entries(value).map(([k, v]) => (
          <div key={k}>
            <dt>{k.replaceAll("_", " ")}</dt>
            <dd>
              {typeof v === "object" ? <Data value={v} /> : String(v ?? "—")}
            </dd>
          </div>
        ))}
      </dl>
    );
  return <p>{String(value)}</p>;
}
