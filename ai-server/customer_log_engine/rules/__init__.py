from .authentication import RULES as ACCESS
from .transactions import RULES as PAYMENTS

RULES = {r.rule_id: r for r in ACCESS + PAYMENTS}
