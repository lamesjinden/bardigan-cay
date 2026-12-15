### Mermaid Example

This page contains a `mermaid` diagram.


```mermaid
  graph TD;
      A-->B;
      A-->C;
      B-->D;
      C-->D;
```

----

The diagram should have rendered above.

----

### Mermaid in a Workspace

A [[WorkspaceExample]] card can render a diagram with `view/mermaid`. The component takes the diagram source as a string, so the code can build the source from data.

----

:workspace

{:eval-on-load true
 :layout :horizontal
 :workspace/title "Mermaid from data"}

(def edges [["A" "B"] ["A" "C"] ["B" "D"] ["C" "D"]])

(def source
  (->> edges
       (map (fn [[from to]] (str "  " from "-->" to ";")))
       (cons "graph TD;")
       (clojure.string/join "\n")))

[:div
 [view/mermaid source]]
