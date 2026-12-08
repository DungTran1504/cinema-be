{{- define "cinema-service.name" -}}
{{- required "values.name là bắt buộc" .Values.name -}}
{{- end }}

{{- define "cinema-service.selector" -}}
app.kubernetes.io/name: {{ include "cinema-service.name" . }}
{{- end }}

{{- define "cinema-service.labels" -}}
{{ include "cinema-service.selector" . }}
app.kubernetes.io/part-of: cinema-services
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}
