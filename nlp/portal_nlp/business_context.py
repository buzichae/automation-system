"""Map trusted portal business IDs to stable, existing knowledge scope keys.

Knowledge/engine scopes remain strings so existing PDFs, snapshots and question
history need no rewrite. Only the portal registry owns their ID association.
Names are reserved after a rename: a different ID must never inherit old data.
"""
from copy import deepcopy


class InvalidBusinessContext(ValueError):
    pass


class BusinessContextConflict(ValueError):
    pass


def _name(value):
    if (not isinstance(value, str) or not value.strip() or value != value.strip()
            or len(value) > 100 or ";" in value
            or any(ord(char) < 32 or ord(char) == 127 for char in value)):
        raise InvalidBusinessContext("Invalid business name")
    return value


def resolve_business_context(values, registry, known_businesses=()):
    """Return {stable scope: current label}, updated registry; mutate no input.

    All input is validated before binding anything. The caller persists the
    returned registry in one transaction, including bindings to legacy scopes.
    """
    if not isinstance(values, list) or len(values) > 128:
        raise InvalidBusinessContext("Invalid business list")
    registry = deepcopy(registry)
    owners = {alias: ident for ident, row in registry.items() for alias in row["aliases"]}
    if all(isinstance(value, str) for value in values):
        names = list(dict.fromkeys(_name(value) for value in values))
        resolved = {}
        for name in names:
            owner = owners.get(name)
            if owner is None:
                resolved[name] = name
            else:
                row = registry[owner]
                if row["name"] != name:
                    raise BusinessContextConflict("Retired business name")
                resolved[row["scope_key"]] = name
        return resolved, registry

    businesses, ids, names = [], set(), set()
    for value in values:
        if not isinstance(value, dict) or set(value) != {"id", "name"}:
            raise InvalidBusinessContext("Expected business ID and name")
        ident, name = value["id"], _name(value["name"])
        if type(ident) is not int or not 1 <= ident <= 9223372036854775807:
            raise InvalidBusinessContext("Invalid business ID")
        if ident in ids or name in names:
            raise InvalidBusinessContext("Duplicate business ID or name")
        ids.add(ident)
        names.add(name)
        businesses.append((str(ident), name))

    known = set(known_businesses)
    resolved = {}
    for ident, name in businesses:
        row = registry.get(ident)
        owner = owners.get(name)
        if owner is not None and owner != ident:
            raise BusinessContextConflict("Business name belongs to another ID")
        if row is None:
            row = registry[ident] = {"scope_key": name, "name": name, "aliases": [name]}
        elif name != row["scope_key"] and name in known:
            # Do not silently associate another existing, unbound knowledge
            # scope with this ID while renaming its display label.
            raise BusinessContextConflict("Name overlaps existing knowledge")
        if name not in row["aliases"]:
            row["aliases"].append(name)
        row["name"] = name
        owners[name] = ident
        resolved[row["scope_key"]] = name
    return resolved, registry


def display_businesses(value, labels):
    """Translate only structured business fields; never rewrite answer text."""
    if not labels:
        return value
    if isinstance(value, list):
        return [display_businesses(item, labels) for item in value]
    if not isinstance(value, dict):
        return value
    result = {}
    for key, item in value.items():
        if key == "business" and isinstance(item, str):
            result[key] = ";".join(labels.get(part.strip(), part.strip()) for part in item.split(";"))
        elif key == "businesses" and isinstance(item, list):
            result[key] = [labels.get(part, part) if isinstance(part, str) else part for part in item]
        else:
            result[key] = display_businesses(item, labels)
    return result
