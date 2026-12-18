{{- define "fintech-service.name" -}}
{{- default .Release.Name .Values.nameOverride -}}
{{- end -}}

{{- define "fintech-service.labels" -}}
app.kubernetes.io/name: {{ include "fintech-service.name" . }}
app.kubernetes.io/part-of: fintech-platform
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end -}}

{{- define "fintech-service.selectorLabels" -}}
app.kubernetes.io/name: {{ include "fintech-service.name" . }}
{{- end -}}

{{/* Fail the release rather than deploy an unpinned image (values.yaml rationale). */}}
{{- define "fintech-service.image" -}}
{{- $tag := required "image.tag must be set explicitly - CI passes the git SHA" .Values.image.tag -}}
{{ .Values.image.repository }}/{{ include "fintech-service.name" . }}:{{ $tag }}
{{- end -}}
