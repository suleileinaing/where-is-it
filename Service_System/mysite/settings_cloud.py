"""Settings for the PythonAnywhere deployment; local development stays unchanged."""
from .settings import *

DEBUG = False
ALLOWED_HOSTS = ['sulei2707.pythonanywhere.com']
CSRF_TRUSTED_ORIGINS = ['https://sulei2707.pythonanywhere.com']
SESSION_COOKIE_SECURE = True
CSRF_COOKIE_SECURE = True
