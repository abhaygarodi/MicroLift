{{/* The name of every object: the release name unless nameOverride is set. */}}
{{- define "microlift-service.name" -}}
{{- default .Release.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "microlift-service.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/* Labels that never change for a release; Deployments cannot change their selector. */}}
{{- define "microlift-service.selectorLabels" -}}
app.kubernetes.io/name: {{ include "microlift-service.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}

{{- define "microlift-service.labels" -}}
{{ include "microlift-service.selectorLabels" . }}
app.kubernetes.io/component: {{ .Values.component }}
app.kubernetes.io/part-of: microlift
{{- with .Values.image.tag }}
app.kubernetes.io/version: {{ . | trunc 63 | trimSuffix "-" | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ include "microlift-service.chart" . }}
{{- end -}}

{{/* repository:tag, or repository:tag@digest when the digest is known. */}}
{{- define "microlift-service.image" -}}
{{- $repository := required "image.repository is required" .Values.image.repository -}}
{{- $tag := required "image.tag is required: the commit the image was built from" .Values.image.tag -}}
{{- if .Values.image.digest -}}
{{ $repository }}:{{ $tag }}@{{ .Values.image.digest }}
{{- else -}}
{{ $repository }}:{{ $tag }}
{{- end -}}
{{- end -}}

{{- define "microlift-service.secretName" -}}
{{- default (printf "%s-secrets" (include "microlift-service.name" .)) .Values.secretEnv.secretName -}}
{{- end -}}

{{/* One HTTP probe; the port is the container's named port. */}}
{{- define "microlift-service.probe" -}}
httpGet:
  path: {{ .probe.path }}
  port: http
periodSeconds: {{ .probe.periodSeconds }}
failureThreshold: {{ .probe.failureThreshold }}
timeoutSeconds: {{ .timeoutSeconds }}
{{- end -}}
